package pt.ubi.di.pdm.modadebolsa;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import pt.ubi.di.pdm.modadebolsa.data.AppDatabase;
import pt.ubi.di.pdm.modadebolsa.data.CaracteristicasTecido;
import pt.ubi.di.pdm.modadebolsa.data.CategoriaMolde;
import pt.ubi.di.pdm.modadebolsa.data.Cor;
import pt.ubi.di.pdm.modadebolsa.data.CorProjeto;
import pt.ubi.di.pdm.modadebolsa.data.Equipa;
import pt.ubi.di.pdm.modadebolsa.data.Item;
import pt.ubi.di.pdm.modadebolsa.data.MembroEquipa;
import pt.ubi.di.pdm.modadebolsa.data.Molde;
import pt.ubi.di.pdm.modadebolsa.data.MoldeProjeto;
import pt.ubi.di.pdm.modadebolsa.data.Projeto;
import pt.ubi.di.pdm.modadebolsa.data.Tecido;
import pt.ubi.di.pdm.modadebolsa.data.TecidoProjeto;
import pt.ubi.di.pdm.modadebolsa.data.Utilizador;
import pt.ubi.di.pdm.modadebolsa.data.dao.CaracteristicasTecidoDao;
import pt.ubi.di.pdm.modadebolsa.data.dao.CategoriaMoldeDao;
import pt.ubi.di.pdm.modadebolsa.data.dao.CorDao;
import pt.ubi.di.pdm.modadebolsa.data.dao.EquipaDao;
import pt.ubi.di.pdm.modadebolsa.data.dao.ItemDao;
import pt.ubi.di.pdm.modadebolsa.data.dao.MoldeDao;
import pt.ubi.di.pdm.modadebolsa.data.dao.ProjetoDao;
import pt.ubi.di.pdm.modadebolsa.data.dao.TecidoDao;
import pt.ubi.di.pdm.modadebolsa.data.dao.UtilizadorDao;
import pt.ubi.di.pdm.modadebolsa.data.repository.DatabaseExecutor;

public class SincronizadorSupabase {

    private static final String TAG = "SincronizadorSB";
    private static final String SUPABASE_URL = "https://vjqvzvoijendzefjpfbp.supabase.co";
    private static final String SUPABASE_ANON_KEY = "sb_publishable_TTBDalIlfgb0pzXIq5Bnrw_eXrnQgM6";

    /** Serializa sincronização completa e operações directas (evita pull a meio de um envio). */
    private static final ReentrantLock LOCK = new ReentrantLock();
    /** Evita dois refresh em simultâneo (o refresh token do Supabase é de uso único). */
    private static final Object REFRESH_LOCK = new Object();

    private static final MediaType JSON_MEDIA = MediaType.get("application/json; charset=utf-8");
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .build();

    public interface SyncCallback {
        void onConcluido(boolean sucesso, String detalhe);
    }

    private final Context appContext;
    private final AppDatabase db;
    private final SessaoManager sessaoManager;
    private final SupabaseAuth supabaseAuth;
    private final FilaPendentes filaPendentes;

    public SincronizadorSupabase(Context context) {
        this.appContext = context.getApplicationContext();
        this.db = AppDatabase.getInstance(this.appContext);
        this.sessaoManager = new SessaoManager(this.appContext);
        this.supabaseAuth = new SupabaseAuth(this.appContext);
        this.filaPendentes = new FilaPendentes(this.appContext);
    }

    public boolean temInternet() {
        ConnectivityManager cm = (ConnectivityManager) appContext.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        Network net = cm.getActiveNetwork();
        if (net == null) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(net);
        return caps != null && (
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        );
    }

    private String obterBearerToken() {
        return SUPABASE_ANON_KEY;
    }

    public String obterTokenSessaoSeExistir() {
        if (supabaseAuth != null && supabaseAuth.getAccessToken() != null
                && !supabaseAuth.getAccessToken().trim().isEmpty()) {
            return supabaseAuth.getAccessToken().trim();
        }
        if (sessaoManager != null && sessaoManager.obterAccessToken() != null
                && !sessaoManager.obterAccessToken().trim().isEmpty()) {
            return sessaoManager.obterAccessToken().trim();
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Sessão / tokens
    // ------------------------------------------------------------------

    /** Lê o "exp" do JWT localmente (sem rede). Devolve true se expirou ou expira em < 60 s. */
    private boolean jwtExpirado(String jwt) {
        try {
            String[] partes = jwt.split("\\.");
            if (partes.length < 2) return true;
            byte[] dec = Base64.decode(partes[1], Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            JSONObject payload = new JSONObject(new String(dec, StandardCharsets.UTF_8));
            long exp = payload.optLong("exp", 0L);
            if (exp <= 0L) return false;
            return (System.currentTimeMillis() / 1000L) >= (exp - 60L);
        } catch (Exception e) {
            return true;
        }
    }

    private String obterRefreshTokenSeExistir() {
        String rt = supabaseAuth.getRefreshToken();
        if (rt != null && !rt.trim().isEmpty()) return rt.trim();
        rt = sessaoManager.obterRefreshToken();
        if (rt != null && !rt.trim().isEmpty()) return rt.trim();
        return null;
    }

    private void guardarNovoTokenSessao(String novoAccessToken, String novoRefreshToken) {
        if (novoAccessToken == null || novoAccessToken.trim().isEmpty()) return;
        String tk = novoAccessToken.trim();
        supabaseAuth.guardarSessao(tk, novoRefreshToken);
        sessaoManager.definirAccessToken(tk);
        if (novoRefreshToken != null && !novoRefreshToken.trim().isEmpty()) {
            sessaoManager.definirRefreshToken(novoRefreshToken.trim());
        }
    }

    /** Renova a sessão com o refresh token. Devolve o novo access token ou null. */
    private String renovarComRefreshToken() {
        synchronized (REFRESH_LOCK) {
            // Outra thread pode já ter renovado entretanto.
            String atual = obterTokenSessaoSeExistir();
            if (atual != null && !jwtExpirado(atual)) return atual;

            String refreshToken = obterRefreshTokenSeExistir();
            if (refreshToken == null || refreshToken.isEmpty()) {
                Log.w(TAG, "Sem refresh token guardado; é preciso iniciar sessão online outra vez.");
                return null;
            }
            try {
                URL url = new URL(SUPABASE_URL + "/auth/v1/token?grant_type=refresh_token");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setRequestMethod("POST");
                conn.setRequestProperty("apikey", SUPABASE_ANON_KEY);
                conn.setRequestProperty("Authorization", "Bearer " + SUPABASE_ANON_KEY);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setDoOutput(true);
                JSONObject body = new JSONObject();
                body.put("refresh_token", refreshToken);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(body.toString().getBytes(StandardCharsets.UTF_8));
                }
                int code = conn.getResponseCode();
                String corpo = lerResposta(conn, code);
                conn.disconnect();
                if (code >= 200 && code < 300) {
                    JSONObject resp = new JSONObject(corpo);
                    String novoAccess = resp.optString("access_token", "").trim();
                    String novoRefresh = resp.optString("refresh_token", refreshToken).trim();
                    if (!novoAccess.isEmpty()) {
                        guardarNovoTokenSessao(novoAccess, novoRefresh);
                        return novoAccess;
                    }
                } else {
                    Log.w(TAG, "Refresh do token falhou: HTTP " + code + " " + corpo);
                }
            } catch (Exception e) {
                Log.w(TAG, "Não foi possível renovar token: " + e.getMessage());
            }
            return null;
        }
    }

    /**
     * Devolve um access token válido (não expirado) ou null se não existir sessão utilizável.
     * A validade é verificada localmente, sem pedido de rede.
     */
    public String renovarOuObterTokenValido() {
        String atual = obterTokenSessaoSeExistir();
        if (atual != null && !atual.isEmpty() && !jwtExpirado(atual)) {
            return atual;
        }
        return renovarComRefreshToken();
    }

    /** Token do utilizador autenticado, ou a chave anónima se não houver sessão válida. */
    private String obterTokenSessaoOuAnon() {
        String t = renovarOuObterTokenValido();
        if (t != null && !t.isEmpty()) return t;
        Log.w(TAG, "Sem sessão Supabase válida; a usar a chave anónima.");
        return SUPABASE_ANON_KEY;
    }

    /** UUID guardado no login, se pertencer ao mesmo e-mail (ou se o e-mail for desconhecido). */
    public String obterUuidUtilizadorGuardado(String email) {
        String uid = supabaseAuth.getUserId();
        String em = supabaseAuth.getUserEmail();
        if (uid == null || uid.trim().isEmpty()) return "";
        if (email == null || email.trim().isEmpty()
                || (em != null && email.trim().equalsIgnoreCase(em.trim()))) {
            return uid.trim();
        }
        return "";
    }

    public FilaPendentes.OperacaoSender criarOperacaoSender() {
        return new FilaPendentes.OperacaoSender() {
            @Override
            public void enviarEquipa(String nomeEquipa) throws Exception {
                enviarEquipaDiretoSupabase(nomeEquipa);
            }

            @Override
            public void editarEquipa(String nomeAntigo, String novoNome) throws Exception {
                editarEquipaDiretoSupabase(nomeAntigo, novoNome);
            }

            @Override
            public void eliminarEquipa(String nomeEquipa) throws Exception {
                eliminarEquipaDiretoSupabase(nomeEquipa);
            }

            @Override
            public void enviarProjeto(int idEquipa, String nomeProjeto) throws Exception {
                enviarProjetoDiretoSupabase(idEquipa, nomeProjeto);
            }

            @Override
            public void editarProjeto(int idEquipa, String nomeAntigo, String novoNome) throws Exception {
                editarProjetoDiretoSupabase(idEquipa, nomeAntigo, novoNome);
            }

            @Override
            public void eliminarProjeto(int idEquipa, String nomeProjeto) throws Exception {
                eliminarProjetoDiretoSupabase(idEquipa, nomeProjeto);
            }

            @Override
            public void enviarItem(int idProjeto, String conteudo, boolean concluido) throws Exception {
                enviarItemDiretoSupabase(idProjeto, conteudo, concluido);
            }

            @Override
            public void editarItem(int idProjeto, String conteudoAntigo, String novoConteudo) throws Exception {
                editarItemDiretoSupabase(idProjeto, conteudoAntigo, novoConteudo);
            }

            @Override
            public void atualizarConcluidoItem(int idProjeto, String conteudo, boolean concluido) throws Exception {
                atualizarConcluidoItemDiretoSupabase(idProjeto, conteudo, concluido);
            }

            @Override
            public void eliminarItem(int idProjeto, String conteudo) throws Exception {
                eliminarItemDiretoSupabase(idProjeto, conteudo);
            }

            @Override
            public void alterarAssociacao(
                    boolean adicionar,
                    int idProjeto,
                    String tabelaAssociacao,
                    String colunaFilho,
                    String chaveLocal
            ) throws Exception {
                alterarAssociacaoDiretoSupabase(
                        adicionar, idProjeto, tabelaAssociacao, colunaFilho, chaveLocal
                );
            }

            @Override
            public void atualizarProjeto(int idProjeto, String nomeAntigo) throws Exception {
                atualizarProjetoDiretoSupabase(idProjeto, nomeAntigo);
            }

            @Override
            public void atualizarFavorito(String tabela, String chave, boolean favorito) throws Exception {
                atualizarFavoritoDiretoSupabase(tabela, chave, favorito);
            }
        };
    }

    public void sincronizarTudo(SyncCallback callback) {
        DatabaseExecutor.getExecutor().execute(() -> {
            if (!temInternet()) {
                Log.w(TAG, "Sem ligação à internet; app continua em modo local/offline.");
                if (callback != null) {
                    callback.onConcluido(false, "Sem ligação à internet");
                }
                return;
            }

            // 1) Enviar primeiro tudo o que está pendente (FORA do LOCK do sincronizador: a ordem de
            //    locks tem de ser sempre fila -> sincronizador, para não haver deadlock).
            //    Se falhar NÃO fazemos o pull: ele sobrescreveria (ou apagaria) alterações locais
            //    que ainda não chegaram ao servidor.
            try {
                filaPendentes.processarPendentes(criarOperacaoSender());
            } catch (Exception eFila) {
                String erroFila = eFila.getMessage() != null ? eFila.getMessage() : eFila.getClass().getSimpleName();
                Log.e(TAG, "Fila de pendentes falhou; pull cancelado: " + erroFila, eFila);
                if (callback != null) {
                    callback.onConcluido(false, "Há alterações por enviar: " + erroFila);
                }
                return;
            }

            boolean sucesso = false;
            String detalhe;
            LOCK.lock();
            try {
                if (filaPendentes.temPendentes()) {
                    // Entrou alguma operação enquanto esperávamos pelo LOCK
                    detalhe = "Há alterações por enviar";
                } else {
                    sincronizarCategorias();
                    sincronizarCaracteristicasTecido();
                    sincronizarTecidos();
                    sincronizarMoldes();
                    sincronizarCores();
                    sincronizarEquipasEMembros();

                    sincronizarProjetos();
                    sincronizarItens();
                    sincronizarAssociacoesProjeto();

                    Log.d(TAG, "Sincronização completa concluída.");
                    sucesso = true;
                    detalhe = "Sincronizado";
                }
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                Log.e(TAG, "Falha na sincronização: " + msg, e);
                detalhe = msg;
            } finally {
                LOCK.unlock();
            }

            if (callback != null) {
                callback.onConcluido(sucesso, detalhe);
            }
        });
    }

    public void enviarEquipaDiretoSupabase(String nomeEquipa) throws Exception {
        LOCK.lock();
        try {
            enviarEquipaDiretoSupabaseInterno(nomeEquipa);
        } finally {
            LOCK.unlock();
        }
    }

    private void enviarEquipaDiretoSupabaseInterno(String nomeEquipa) throws Exception {
        if (nomeEquipa == null || nomeEquipa.trim().isEmpty()) return;
        String nomeLimpo = nomeEquipa.trim();
        JSONArray existentes = get("equipa", "select=id_equipa,nome&nome=eq." + encode(nomeLimpo));
        if (existentes.length() == 0) {
            JSONObject body = new JSONObject();
            body.put("nome", nomeLimpo);
            post("equipa", body);
        }
        garantirMembroAtualNaEquipa(nomeLimpo);
    }

    public void garantirMembroAtualNaEquipa(String nomeEquipa) throws Exception {
        if (nomeEquipa == null || nomeEquipa.trim().isEmpty()) return;
        LOCK.lock();
        try {
            garantirMembroAtualNaEquipaInterno(nomeEquipa.trim());
        } finally {
            LOCK.unlock();
        }
    }

    private void garantirMembroAtualNaEquipaInterno(String nomeEquipa) throws Exception {
        String uuid = "";
        String email = "";

        String token = renovarOuObterTokenValido();
        if (token != null && !token.isEmpty()) {
            try {
                JSONObject userObj = obterUserAuthSupabase(token);
                uuid = userObj.optString("id", "").trim();
                email = limparEmailJson(userObj, "email");
            } catch (Exception e) {
                Log.w(TAG, "/auth/v1/user falhou: " + e.getMessage());
            }
        }

        int idAtivo = sessaoManager.obterUtilizadorAtivo();
        if (idAtivo != -1) {
            Utilizador uLocal = db.utilizadorDao().obterPorId(idAtivo);
            if (uLocal != null && email.isEmpty() && emailValido(uLocal.email)) {
                email = uLocal.email.trim();
            }
        }

        // UUID guardado no login (não precisa de rede nem de token válido)
        if (uuid.isEmpty()) {
            uuid = obterUuidUtilizadorGuardado(email);
        }

        if (uuid.isEmpty() && !email.isEmpty()) {
            JSONArray membrosComEmail = get("membro_equipa", "select=id_utilizador,email&email=eq." + encode(email));
            for (int i = 0; i < membrosComEmail.length(); i++) {
                String u = membrosComEmail.getJSONObject(i).optString("id_utilizador", "").trim();
                if (!u.isEmpty()) {
                    uuid = u;
                    break;
                }
            }
        }

        // CORREÇÃO: id_utilizador é NOT NULL em membro_equipa. Sem UUID não se insere nada;
        // lança-se erro para a operação ficar na fila e ser repetida quando houver sessão.
        if (uuid.isEmpty()) {
            throw new Exception("Sem sessão Supabase válida (uuid vazio): inicia sessão online para ligar a equipa ao teu utilizador");
        }

        JSONArray eqs = get("equipa", "select=id_equipa,nome&nome=eq." + encode(nomeEquipa));
        if (eqs.length() == 0) {
            Log.w(TAG, "Equipa remota '" + nomeEquipa + "' não encontrada ao garantir membro.");
            return;
        }
        int idEqRem = eqs.getJSONObject(0).optInt("id_equipa", -1);
        if (idEqRem <= 0) return;

        JSONArray membros = get("membro_equipa", "select=id_equipa,id_utilizador,email&id_equipa=eq." + idEqRem);
        boolean jaExiste = false;
        for (int i = 0; i < membros.length(); i++) {
            JSONObject m = membros.getJSONObject(i);
            String uidM = m.optString("id_utilizador", "").trim();
            String emM = limparEmailJson(m, "email");
            if (uuid.equalsIgnoreCase(uidM) || (!email.isEmpty() && email.equalsIgnoreCase(emM))) {
                jaExiste = true;
                break;
            }
        }

        if (!jaExiste) {
            JSONObject body = new JSONObject();
            body.put("id_equipa", idEqRem);
            body.put("id_utilizador", uuid);
            if (!email.isEmpty()) {
                body.put("email", email);
            }
            try {
                post("membro_equipa", body);
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : "";
                if (!msg.contains("HTTP 409")) {
                    throw e; // já não é engolido: a fila volta a tentar
                }
            }
        } else if (!email.isEmpty()) {
            try {
                JSONObject patchBody = new JSONObject();
                patchBody.put("email", email);
                patch("membro_equipa",
                        "id_equipa=eq." + idEqRem + "&id_utilizador=eq." + encode(uuid), patchBody);
            } catch (Exception e) {
                Log.w(TAG, "Não foi possível actualizar o e-mail do membro: " + e.getMessage());
            }
        }
    }

    public void editarEquipaDiretoSupabase(String nomeAntigo, String novoNome) throws Exception {
        LOCK.lock();
        try {
            editarEquipaDiretoSupabaseInterno(nomeAntigo, novoNome);
        } finally {
            LOCK.unlock();
        }
    }

    private void editarEquipaDiretoSupabaseInterno(String nomeAntigo, String novoNome) throws Exception {
        String antigoLimpo = nomeAntigo != null ? nomeAntigo.trim() : "";
        String novoLimpo = novoNome != null ? novoNome.trim() : "";
        if (novoLimpo.isEmpty()) return;

        JSONArray todasRemotas = get("equipa", "select=id_equipa,nome&order=id_equipa.asc");
        JSONObject alvoRemoto = null;

        if (!antigoLimpo.isEmpty()) {
            for (int i = 0; i < todasRemotas.length(); i++) {
                JSONObject o = todasRemotas.getJSONObject(i);
                if (antigoLimpo.equalsIgnoreCase(o.optString("nome", "").trim())) {
                    alvoRemoto = o;
                    break;
                }
            }
        }
        if (alvoRemoto == null) {
            for (int i = 0; i < todasRemotas.length(); i++) {
                JSONObject o = todasRemotas.getJSONObject(i);
                if (novoLimpo.equalsIgnoreCase(o.optString("nome", "").trim())) {
                    alvoRemoto = o;
                    break;
                }
            }
        }

        JSONObject body = new JSONObject();
        body.put("nome", novoLimpo);

        if (alvoRemoto != null) {
            int idEqRem = alvoRemoto.optInt("id_equipa", -1);
            String nomeRemAtual = alvoRemoto.optString("nome", "").trim();
            if (!novoLimpo.equals(nomeRemAtual)) {
                if (idEqRem > 0) {
                    patch("equipa", "id_equipa=eq." + idEqRem, body);
                } else {
                    patch("equipa", "nome=eq." + encode(nomeRemAtual), body);
                }
            }
        } else {
            post("equipa", body);
        }

        garantirMembroAtualNaEquipa(novoLimpo);
    }

    public void eliminarEquipaDiretoSupabase(String nomeEquipa) throws Exception {
        LOCK.lock();
        try {
            eliminarEquipaDiretoSupabaseInterno(nomeEquipa);
        } finally {
            LOCK.unlock();
        }
    }

    private void eliminarEquipaDiretoSupabaseInterno(String nomeEquipa) throws Exception {
        delete("equipa", "nome=eq." + encode(nomeEquipa));
    }

    public void enviarProjetoDiretoSupabase(int idEquipaLocal, String nomeProjeto) throws Exception {
        LOCK.lock();
        try {
            enviarProjetoDiretoSupabaseInterno(idEquipaLocal, nomeProjeto);
        } finally {
            LOCK.unlock();
        }
    }

    private void enviarProjetoDiretoSupabaseInterno(int idEquipaLocal, String nomeProjeto) throws Exception {
        int idEquipaRemoto = resolverIdEquipaRemotoPorLocal(idEquipaLocal);
        if (idEquipaRemoto <= 0) {
            Equipa eLocal = db.equipaDao().obterPorId(idEquipaLocal);
            if (eLocal != null && eLocal.nome != null && !eLocal.nome.trim().isEmpty()) {
                enviarEquipaDiretoSupabase(eLocal.nome.trim());
                idEquipaRemoto = resolverIdEquipaRemotoPorLocal(idEquipaLocal);
            }
        }
        if (idEquipaRemoto <= 0) {
            throw new Exception("id_equipa remoto não encontrado para idLocal=" + idEquipaLocal);
        }
        JSONObject body = new JSONObject();
        body.put("id_equipa", idEquipaRemoto);
        body.put("nome", nomeProjeto);
        post("projeto", body);
    }

    public void editarProjetoDiretoSupabase(int idEquipaLocal, String nomeAntigo, String novoNome) throws Exception {
        LOCK.lock();
        try {
            editarProjetoDiretoSupabaseInterno(idEquipaLocal, nomeAntigo, novoNome);
        } finally {
            LOCK.unlock();
        }
    }

    private void editarProjetoDiretoSupabaseInterno(int idEquipaLocal, String nomeAntigo, String novoNome) throws Exception {
        String antigoLimpo = nomeAntigo != null ? nomeAntigo.trim() : "";
        String novoLimpo = novoNome != null ? novoNome.trim() : "";
        if (novoLimpo.isEmpty()) return;

        int idEquipaRemoto = resolverIdEquipaRemotoPorLocal(idEquipaLocal);
        JSONArray remotos = get("projeto", "select=id_projeto,id_equipa,nome&order=id_projeto.asc");
        JSONObject alvoRemoto = null;

        for (int i = 0; i < remotos.length(); i++) {
            JSONObject o = remotos.getJSONObject(i);
            int idEqR = o.optInt("id_equipa", -1);
            String nomeR = o.optString("nome", "").trim();
            boolean mesmaEquipa = (idEquipaRemoto <= 0 || idEqR == idEquipaRemoto);
            if (mesmaEquipa && !antigoLimpo.isEmpty() && antigoLimpo.equalsIgnoreCase(nomeR)) {
                alvoRemoto = o;
                break;
            }
        }
        if (alvoRemoto == null) {
            for (int i = 0; i < remotos.length(); i++) {
                JSONObject o = remotos.getJSONObject(i);
                int idEqR = o.optInt("id_equipa", -1);
                String nomeR = o.optString("nome", "").trim();
                boolean mesmaEquipa = (idEquipaRemoto <= 0 || idEqR == idEquipaRemoto);
                if (mesmaEquipa && novoLimpo.equalsIgnoreCase(nomeR)) {
                    alvoRemoto = o;
                    break;
                }
            }
        }

        JSONObject body = new JSONObject();
        body.put("nome", novoLimpo);

        if (alvoRemoto != null) {
            int idProjRem = alvoRemoto.optInt("id_projeto", -1);
            String nomeRemAtual = alvoRemoto.optString("nome", "").trim();
            if (!novoLimpo.equals(nomeRemAtual)) {
                if (idProjRem > 0) {
                    patch("projeto", "id_projeto=eq." + idProjRem, body);
                } else {
                    String filtro = (idEquipaRemoto > 0 ? "id_equipa=eq." + idEquipaRemoto + "&" : "")
                            + "nome=eq." + encode(nomeRemAtual);
                    patch("projeto", filtro, body);
                }
            }
        } else {
            if (idEquipaRemoto > 0) {
                body.put("id_equipa", idEquipaRemoto);
            }
            post("projeto", body);
        }
    }

    public void eliminarProjetoDiretoSupabase(int idEquipaLocal, String nomeProjeto) throws Exception {
        LOCK.lock();
        try {
            eliminarProjetoDiretoSupabaseInterno(idEquipaLocal, nomeProjeto);
        } finally {
            LOCK.unlock();
        }
    }

    private void eliminarProjetoDiretoSupabaseInterno(int idEquipaLocal, String nomeProjeto) throws Exception {
        int idEquipaRemoto = resolverIdEquipaRemotoPorLocal(idEquipaLocal);
        String filtro = "nome=eq." + encode(nomeProjeto);
        if (idEquipaRemoto > 0) {
            filtro = "id_equipa=eq." + idEquipaRemoto + "&" + filtro;
        }
        delete("projeto", filtro);
    }

    private int assegurarProjetoRemotoOuIgnorarOrfao(int idProjetoLocal) throws Exception {
        int idProjetoRemoto = resolverIdProjetoRemoto(idProjetoLocal);
        if (idProjetoRemoto > 0) {
            return idProjetoRemoto;
        }
        Projeto pLocal = db.projetoDao().obterPorId(idProjetoLocal);
        if (pLocal == null) {
            Log.w(TAG, "Projeto local idLocal=" + idProjetoLocal + " já não existe no Room; operação ignorada.");
            return -1;
        }
        if (pLocal.nome != null && !pLocal.nome.trim().isEmpty()) {
            enviarProjetoDiretoSupabase(pLocal.idEquipa, pLocal.nome.trim());
            idProjetoRemoto = resolverIdProjetoRemoto(idProjetoLocal);
        }
        if (idProjetoRemoto <= 0) {
            Log.w(TAG, "id_projeto remoto não encontrado para idLocal=" + idProjetoLocal + "; operação ignorada.");
            return -1;
        }
        return idProjetoRemoto;
    }

    public void enviarItemDiretoSupabase(int idProjetoLocal, String conteudo, boolean concluido) throws Exception {
        LOCK.lock();
        try {
            enviarItemDiretoSupabaseInterno(idProjetoLocal, conteudo, concluido);
        } finally {
            LOCK.unlock();
        }
    }

    private void enviarItemDiretoSupabaseInterno(int idProjetoLocal, String conteudo, boolean concluido) throws Exception {
        int idProjetoRemoto = assegurarProjetoRemotoOuIgnorarOrfao(idProjetoLocal);
        if (idProjetoRemoto <= 0) return;
        JSONObject body = new JSONObject();
        body.put("id_projeto", idProjetoRemoto);
        body.put("conteudo", conteudo);
        body.put("concluido", concluido);
        post("item", body);
    }

    public void editarItemDiretoSupabase(int idProjetoLocal, String conteudoAntigo, String novoConteudo) throws Exception {
        LOCK.lock();
        try {
            editarItemDiretoSupabaseInterno(idProjetoLocal, conteudoAntigo, novoConteudo);
        } finally {
            LOCK.unlock();
        }
    }

    private void editarItemDiretoSupabaseInterno(int idProjetoLocal, String conteudoAntigo, String novoConteudo) throws Exception {
        int idProjetoRemoto = assegurarProjetoRemotoOuIgnorarOrfao(idProjetoLocal);
        if (idProjetoRemoto <= 0) return;
        String filtro = (conteudoAntigo != null && !conteudoAntigo.trim().isEmpty()) ? conteudoAntigo : novoConteudo;
        JSONObject body = new JSONObject();
        body.put("conteudo", novoConteudo);
        patch("item", "id_projeto=eq." + idProjetoRemoto + "&conteudo=eq." + encode(filtro), body);
    }

    public void atualizarConcluidoItemDiretoSupabase(int idProjetoLocal, String conteudo, boolean concluido) throws Exception {
        LOCK.lock();
        try {
            atualizarConcluidoItemDiretoSupabaseInterno(idProjetoLocal, conteudo, concluido);
        } finally {
            LOCK.unlock();
        }
    }

    private void atualizarConcluidoItemDiretoSupabaseInterno(int idProjetoLocal, String conteudo, boolean concluido) throws Exception {
        int idProjetoRemoto = assegurarProjetoRemotoOuIgnorarOrfao(idProjetoLocal);
        if (idProjetoRemoto <= 0) return;
        JSONObject body = new JSONObject();
        body.put("concluido", concluido);
        patch("item", "id_projeto=eq." + idProjetoRemoto + "&conteudo=eq." + encode(conteudo), body);
    }

    public void eliminarItemDiretoSupabase(int idProjetoLocal, String conteudo) throws Exception {
        LOCK.lock();
        try {
            eliminarItemDiretoSupabaseInterno(idProjetoLocal, conteudo);
        } finally {
            LOCK.unlock();
        }
    }

    private void eliminarItemDiretoSupabaseInterno(int idProjetoLocal, String conteudo) throws Exception {
        int idProjetoRemoto = assegurarProjetoRemotoOuIgnorarOrfao(idProjetoLocal);
        if (idProjetoRemoto <= 0) return;
        delete("item", "id_projeto=eq." + idProjetoRemoto + "&conteudo=eq." + encode(conteudo));
    }

    public void alterarAssociacaoDiretoSupabase(
            boolean adicionar,
            int idProjetoLocal,
            String tabelaAssociacao,
            String colunaFilho,
            String chaveLocal
    ) throws Exception {
        LOCK.lock();
        try {
            alterarAssociacaoDiretoSupabaseInterno(adicionar, idProjetoLocal, tabelaAssociacao, colunaFilho, chaveLocal);
        } finally {
            LOCK.unlock();
        }
    }

    private void alterarAssociacaoDiretoSupabaseInterno(
            boolean adicionar,
            int idProjetoLocal,
            String tabelaAssociacao,
            String colunaFilho,
            String chaveLocal
    ) throws Exception {
        int idProjetoRemoto = assegurarProjetoRemotoOuIgnorarOrfao(idProjetoLocal);
        if (idProjetoRemoto <= 0) return;

        if (adicionar) {
            garantirPaiRemotoExiste(tabelaAssociacao, chaveLocal);
        }

        int idFilhoRemoto = resolverIdFilhoRemoto(tabelaAssociacao, chaveLocal);
        if (idFilhoRemoto <= 0) {
            Log.w(TAG, "ID remoto não encontrado em " + tabelaAssociacao + " para chave=" + chaveLocal);
            return;
        }

        if (adicionar) {
            JSONObject body = new JSONObject();
            body.put("id_projeto", idProjetoRemoto);
            body.put(colunaFilho, idFilhoRemoto);
            try {
                post(tabelaAssociacao, body);
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : "";
                if (!msg.contains("HTTP 409")) {
                    throw e;
                }
            }
        } else {
            delete(tabelaAssociacao, "id_projeto=eq." + idProjetoRemoto + "&" + colunaFilho + "=eq." + idFilhoRemoto);
        }
    }

    private void garantirPaiRemotoExiste(String tabelaAssociacao, String chaveLocal) throws Exception {
        if ("tecido_projeto".equals(tabelaAssociacao)) {
            if (resolverIdFilhoRemoto("tecido_projeto", chaveLocal) > 0) return;
            List<Tecido> locais = db.tecidoDao().obterTodos();
            for (Tecido t : locais) {
                if (t.nome != null && chaveLocal.equalsIgnoreCase(t.nome.trim())) {
                    JSONObject body = new JSONObject();
                    body.put("nome", t.nome.trim());
                    if (t.pathDocumentoPDF != null && !t.pathDocumentoPDF.trim().isEmpty()) {
                        body.put("path_documento_pdf", t.pathDocumentoPDF.trim());
                    }
                    if (t.pathImagem != null && !t.pathImagem.trim().isEmpty()) {
                        body.put("path_imagem", t.pathImagem.trim());
                    }
                    body.put("favorito", t.favorito);
                    try {
                        post("tecido", body);
                    } catch (Exception e) {
                        Log.w(TAG, "Aviso ao enviar tecido para Supabase: " + e.getMessage());
                    }
                    return;
                }
            }
        } else if ("molde_projeto".equals(tabelaAssociacao)) {
            if (resolverIdFilhoRemoto("molde_projeto", chaveLocal) > 0) return;
            List<Molde> locais = db.moldeDao().obterTodos();
            for (Molde m : locais) {
                String chaveMolde = (m.pathDocumentoPDF != null && !m.pathDocumentoPDF.trim().isEmpty())
                        ? m.pathDocumentoPDF.trim()
                        : (m.nomeMolde != null ? m.nomeMolde.trim() : "");
                if (!chaveMolde.isEmpty() && chaveLocal.equalsIgnoreCase(chaveMolde)) {
                    JSONObject body = new JSONObject();
                    if (m.pathDocumentoPDF != null && !m.pathDocumentoPDF.trim().isEmpty()) {
                        body.put("path_documento_pdf", m.pathDocumentoPDF.trim());
                    }
                    if (m.pathImagem != null && !m.pathImagem.trim().isEmpty()) {
                        body.put("path_imagem", m.pathImagem.trim());
                    }
                    if (m.creditos != null && !m.creditos.trim().isEmpty()) {
                        body.put("creditos", m.creditos.trim());
                    }
                    if (m.dificuldade != null && !m.dificuldade.trim().isEmpty()) {
                        body.put("dificuldade", m.dificuldade.trim());
                    }
                    body.put("favorito", m.favorito);
                    try {
                        post("molde", body);
                    } catch (Exception e) {
                        Log.w(TAG, "Aviso ao enviar molde para Supabase: " + e.getMessage());
                    }
                    return;
                }
            }
        } else if ("cor_projeto".equals(tabelaAssociacao)) {
            if (resolverIdFilhoRemoto("cor_projeto", chaveLocal) > 0) return;
            List<Cor> locais = db.corDao().obterTodas();
            for (Cor c : locais) {
                if (c.codigoHex != null && chaveLocal.equalsIgnoreCase(c.codigoHex.trim())) {
                    JSONObject body = new JSONObject();
                    body.put("codigo_hex", c.codigoHex.trim());
                    body.put("nome", (c.nome != null && !c.nome.trim().isEmpty()) ? c.nome.trim() : c.codigoHex.trim());
                    body.put("favorito", c.favorito);
                    try {
                        post("cor", body);
                    } catch (Exception e) {
                        Log.w(TAG, "Aviso ao enviar cor para Supabase: " + e.getMessage());
                    }
                    return;
                }
            }
        }
    }

    private void sincronizarCategorias() throws Exception {
        CategoriaMoldeDao dao = db.categoriaMoldeDao();
        JSONArray remotos = get("categoria_molde", "select=id_categoria,nome_categoria&order=id_categoria.asc");
        List<CategoriaMolde> locais = dao.obterTodas();

        for (int i = 0; i < remotos.length(); i++) {
            JSONObject obj = remotos.getJSONObject(i);
            String nome = obj.optString("nome_categoria", "").trim();
            if (nome.isEmpty()) continue;

            boolean existe = false;
            for (CategoriaMolde local : locais) {
                if (nome.equalsIgnoreCase(local.nomeCategoria)) {
                    existe = true;
                    break;
                }
            }
            if (!existe) {
                dao.inserir(new CategoriaMolde(nome));
            }
        }
    }

    private void sincronizarCaracteristicasTecido() throws Exception {
        CaracteristicasTecidoDao dao = db.caracteristicasTecidoDao();
        JSONArray remotos = get(
                "caracteristicas_tecido",
                "select=id_caracteristicas_tecido,composicao,caimento,elasticidade,transparencia,amarrotabilidade,durabilidade"
        );
        List<CaracteristicasTecido> locais = dao.obterTodas();

        for (int i = 0; i < remotos.length(); i++) {
            JSONObject obj = remotos.getJSONObject(i);
            String comp = obj.optString("composicao", "");
            String cai = obj.optString("caimento", "");
            String ela = obj.optString("elasticidade", "");
            String tra = obj.optString("transparencia", "");
            String ama = obj.optString("amarrotabilidade", "");
            String dur = obj.optString("durabilidade", "");

            boolean existe = false;
            for (CaracteristicasTecido c : locais) {
                if (iguais(c.composicao, comp)
                        && iguais(c.caimento, cai)
                        && iguais(c.elasticidade, ela)
                        && iguais(c.transparencia, tra)
                        && iguais(c.amarrotabilidade, ama)
                        && iguais(c.durabilidade, dur)) {
                    existe = true;
                    break;
                }
            }
            if (!existe) {
                dao.inserir(new CaracteristicasTecido(comp, cai, ela, tra, ama, dur));
            }
        }
    }

    private void sincronizarTecidos() throws Exception {
        TecidoDao dao = db.tecidoDao();
        CaracteristicasTecidoDao carDao = db.caracteristicasTecidoDao();
        JSONArray remotos = get(
                "tecido",
                "select=id_tecido,id_caracteristicas_tecido,nome,path_documento_pdf,path_imagem,favorito"
        );
        List<Tecido> locais = dao.obterTodos();
        List<CaracteristicasTecido> carLocais = carDao.obterTodas();

        for (int i = 0; i < remotos.length(); i++) {
            JSONObject obj = remotos.getJSONObject(i);
            String nome = obj.optString("nome", "").trim();
            if (nome.isEmpty()) continue;

            String pdf = obj.optString("path_documento_pdf", null);
            String img = obj.optString("path_imagem", null);
            boolean fav = obj.optBoolean("favorito", false);
            int idCarLocal = !carLocais.isEmpty() ? carLocais.get(0).idCaracteristicasTecido : 1;

            Tecido encontrado = null;
            for (Tecido t : locais) {
                if (nome.equalsIgnoreCase(t.nome)) {
                    encontrado = t;
                    break;
                }
            }

            if (encontrado == null) {
                dao.inserir(new Tecido(nome, pdf, img, idCarLocal, fav));
            } else {
                encontrado.pathDocumentoPDF = pdf;
                encontrado.pathImagem = img;
                encontrado.favorito = fav;
                dao.atualizar(encontrado);
            }
        }
    }

    private void sincronizarMoldes() throws Exception {
        MoldeDao dao = db.moldeDao();
        CategoriaMoldeDao catDao = db.categoriaMoldeDao();
        JSONArray remotos = get(
                "molde",
                "select=id_molde,id_categoria,creditos,path_imagem,path_documento_pdf,dificuldade,favorito"
        );
        List<Molde> locais = dao.obterTodos();
        List<CategoriaMolde> categorias = catDao.obterTodas();
        int fallbackCategoria = !categorias.isEmpty() ? categorias.get(0).idCategoria : 1;

        for (int i = 0; i < remotos.length(); i++) {
            JSONObject obj = remotos.getJSONObject(i);
            String pdf = obj.optString("path_documento_pdf", "");
            String img = obj.optString("path_imagem", "");
            String creditos = obj.optString("creditos", "");
            String dificuldade = obj.optString("dificuldade", "");
            boolean favorito = obj.optBoolean("favorito", false);

            boolean existe = false;
            for (Molde m : locais) {
                if (!pdf.isEmpty() && pdf.equalsIgnoreCase(m.pathDocumentoPDF)) {
                    dao.atualizarFavorito(m.idMolde, favorito);
                    existe = true;
                    break;
                }
            }

            if (!existe) {
                String nomeMolde = !pdf.isEmpty() ? pdf : "Molde #" + obj.optInt("id_molde", i + 1);
                dao.inserir(new Molde(nomeMolde, fallbackCategoria, creditos, img, pdf, dificuldade, favorito));
            }
        }
    }

    private void sincronizarCores() throws Exception {
        CorDao dao = db.corDao();
        JSONArray remotos = get("cor", "select=id_cor,nome,codigo_hex,favorito");
        List<Cor> locais = new ArrayList<>(dao.obterTodas());

        for (int i = 0; i < remotos.length(); i++) {
            JSONObject obj = remotos.getJSONObject(i);
            String hex = obj.optString("codigo_hex", "").trim();
            String nome = obj.optString("nome", "").trim();
            boolean fav = obj.optBoolean("favorito", false);
            if (hex.isEmpty()) continue;

            Cor existente = null;
            for (Cor c : locais) {
                if (hex.equalsIgnoreCase(c.codigoHex)) {
                    existente = c;
                    break;
                }
            }

            if (existente == null) {
                Cor nova = new Cor(hex, fav);
                nova.nome = nome;
                nova.idCor = (int) dao.inserir(nova);
                locais.add(nova);
            } else {
                existente.nome = nome;
                existente.favorito = fav;
                dao.atualizar(existente);
            }
        }
    }

    private boolean emailValido(String valor) {
        if (valor == null) return false;
        String s = valor.trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s) || s.endsWith("@membro")) {
            return false;
        }
        return s.contains("@") && s.indexOf('@') > 0 && s.indexOf('@') < s.length() - 1;
    }

    private String limparEmailJson(JSONObject obj, String chave) {
        if (obj == null || obj.isNull(chave)) {
            return "";
        }
        String val = obj.optString(chave, "").trim();
        return emailValido(val) ? val : "";
    }

    private JSONArray lerMembrosRemotosCombinados(String tokenSessao) throws Exception {
        List<JSONObject> agregados = new ArrayList<>();
        Set<String> chavesVistas = new HashSet<>();

        List<String> tokens = new ArrayList<>();
        tokens.add(obterBearerToken());
        if (tokenSessao != null && !tokenSessao.isEmpty() && !tokenSessao.equals(obterBearerToken())) {
            tokens.add(tokenSessao);
        }

        for (String tk : tokens) {
            JSONArray arr = null;
            try {
                arr = getComToken("membro_equipa", "select=id_equipa,id_utilizador,email", tk);
            } catch (Exception e) {
                try {
                    arr = getComToken("membro_equipa", "select=id_equipa,id_utilizador", tk);
                } catch (Exception ignored) {
                }
            }
            if (arr == null) continue;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject m = arr.getJSONObject(i);
                int idEq = m.optInt("id_equipa", -1);
                String uid = m.optString("id_utilizador", "").trim().toLowerCase(Locale.ROOT);
                String em = limparEmailJson(m, "email").toLowerCase(Locale.ROOT);
                String chave = idEq + "|" + uid + "|" + em;
                if (!chavesVistas.contains(chave)) {
                    chavesVistas.add(chave);
                    agregados.add(m);
                }
            }
        }

        JSONArray resultado = new JSONArray();
        for (JSONObject m : agregados) {
            resultado.put(m);
        }
        return resultado;
    }

    private void sincronizarEquipasEMembros() throws Exception {
        EquipaDao equipaDao = db.equipaDao();
        UtilizadorDao utilizadorDao = db.utilizadorDao();

        String tokenSessao = renovarOuObterTokenValido();
        JSONArray equipasRemotas = get("equipa", "select=id_equipa,nome&order=id_equipa.asc");
        if (equipasRemotas.length() == 0 && tokenSessao != null && !tokenSessao.isEmpty()) {
            equipasRemotas = getComToken("equipa", "select=id_equipa,nome&order=id_equipa.asc", tokenSessao);
        }

        JSONArray membrosRemotos = lerMembrosRemotosCombinados(tokenSessao);

        int idUtilizadorAtivo = sessaoManager.obterUtilizadorAtivo();
        Utilizador utilizadorAtivo = (idUtilizadorAtivo != -1)
                ? utilizadorDao.obterPorId(idUtilizadorAtivo)
                : null;

        String uuidAtual = null;
        String emailAtual = (utilizadorAtivo != null && emailValido(utilizadorAtivo.email))
                ? utilizadorAtivo.email.trim()
                : null;

        if (tokenSessao != null && !tokenSessao.isEmpty()) {
            try {
                JSONObject userObj = obterUserAuthSupabase(tokenSessao);
                uuidAtual = userObj.optString("id", "").trim();
                String emailAuth = limparEmailJson(userObj, "email");
                if (!emailAuth.isEmpty()) {
                    emailAtual = emailAuth;
                }
            } catch (Exception e) {
                Log.w(TAG, "Não foi possível obter utilizador autenticado em /auth/v1/user: " + e.getMessage());
            }
        }

        if (uuidAtual == null || uuidAtual.isEmpty()) {
            uuidAtual = obterUuidUtilizadorGuardado(emailAtual);
        }

        if (emailAtual != null && !emailAtual.isEmpty()) {
            Utilizador porEmail = utilizadorDao.obterPorEmail(emailAtual);
            if (porEmail == null) {
                long novoId = utilizadorDao.inserir(new Utilizador(emailAtual, ""));
                if (novoId > 0) {
                    idUtilizadorAtivo = (int) novoId;
                    sessaoManager.definirUtilizadorAtivo(idUtilizadorAtivo);
                }
            } else {
                idUtilizadorAtivo = porEmail.idUtilizador;
                sessaoManager.definirUtilizadorAtivo(idUtilizadorAtivo);
            }
        }

        Map<String, String> emailPorUuid = new HashMap<>();
        for (int i = 0; i < membrosRemotos.length(); i++) {
            JSONObject mObj = membrosRemotos.getJSONObject(i);
            String uuidM = mObj.optString("id_utilizador", "").trim();
            String emM = limparEmailJson(mObj, "email");
            if (!uuidM.isEmpty() && !emM.isEmpty()) {
                emailPorUuid.put(uuidM.toLowerCase(Locale.ROOT), emM);
            }
            if ((uuidAtual == null || uuidAtual.isEmpty())
                    && emailAtual != null && !emailAtual.isEmpty()
                    && emailAtual.equalsIgnoreCase(emM) && !uuidM.isEmpty()) {
                uuidAtual = uuidM;
            }
        }
        if (uuidAtual != null && !uuidAtual.isEmpty() && emailAtual != null && !emailAtual.isEmpty()) {
            emailPorUuid.put(uuidAtual.toLowerCase(Locale.ROOT), emailAtual);
        }

        if (idUtilizadorAtivo != -1 && ((uuidAtual != null && !uuidAtual.isEmpty()) || (emailAtual != null && !emailAtual.isEmpty()))) {
            for (Equipa eqLocal : equipaDao.obterPorUtilizador(idUtilizadorAtivo)) {
                if (eqLocal.nome == null || eqLocal.nome.trim().isEmpty()) continue;
                int idEqRem = encontrarIdEquipaRemotaPorNome(equipasRemotas, eqLocal.nome.trim());
                if (idEqRem <= 0) {
                    idEqRem = encontrarIdEquipaRemotaPorId(equipasRemotas, eqLocal.idEquipa);
                }
                if (idEqRem > 0) {
                    boolean jaTemMembro = false;
                    for (int k = 0; k < membrosRemotos.length(); k++) {
                        JSONObject m = membrosRemotos.getJSONObject(k);
                        if (m.optInt("id_equipa", -1) == idEqRem) {
                            String uidM = m.optString("id_utilizador", "").trim();
                            String emM = limparEmailJson(m, "email");
                            if ((uuidAtual != null && !uuidAtual.isEmpty() && uuidAtual.equalsIgnoreCase(uidM))
                                    || (emailAtual != null && !emailAtual.isEmpty() && emailAtual.equalsIgnoreCase(emM))) {
                                jaTemMembro = true;
                                break;
                            }
                        }
                    }
                    if (!jaTemMembro) {
                        if (uuidAtual == null || uuidAtual.isEmpty()) {
                            // id_utilizador é NOT NULL: sem UUID não há inserção possível
                            Log.w(TAG, "Sem UUID; não é possível ligar a equipa remota " + idEqRem + " ao utilizador.");
                        } else {
                            JSONObject body = new JSONObject();
                            body.put("id_equipa", idEqRem);
                            body.put("id_utilizador", uuidAtual);
                            if (emailAtual != null && !emailAtual.isEmpty()) {
                                body.put("email", emailAtual);
                            }
                            try {
                                post("membro_equipa", body);
                            } catch (Exception ePost) {
                                String msgPost = ePost.getMessage() != null ? ePost.getMessage() : "";
                                if (!msgPost.contains("HTTP 409")) {
                                    Log.w(TAG, "Falha ao inserir membro_equipa: " + msgPost);
                                }
                            }
                        }
                    }
                }
            }
            membrosRemotos = lerMembrosRemotosCombinados(tokenSessao);
            for (int i = 0; i < membrosRemotos.length(); i++) {
                JSONObject mObj = membrosRemotos.getJSONObject(i);
                String uuidM = mObj.optString("id_utilizador", "").trim();
                String emM = limparEmailJson(mObj, "email");
                if (!uuidM.isEmpty() && !emM.isEmpty()) {
                    emailPorUuid.put(uuidM.toLowerCase(Locale.ROOT), emM);
                }
            }
        }

        Set<Integer> equipasPermitidasRemotas = new HashSet<>();
        for (int i = 0; i < membrosRemotos.length(); i++) {
            JSONObject mObj = membrosRemotos.getJSONObject(i);
            int idEqRem = mObj.optInt("id_equipa", -1);
            String idUserRem = mObj.optString("id_utilizador", "").trim();
            String emUserRem = limparEmailJson(mObj, "email");
            boolean pertenceAoAtual = (uuidAtual != null && !uuidAtual.isEmpty() && uuidAtual.equalsIgnoreCase(idUserRem))
                    || (emailAtual != null && !emailAtual.isEmpty() && emailAtual.equalsIgnoreCase(emUserRem));
            if (idEqRem > 0 && pertenceAoAtual) {
                equipasPermitidasRemotas.add(idEqRem);
            }
        }

        Map<Integer, Integer> mapaRemotoParaLocal = new HashMap<>();
        List<Equipa> equipasLocaisAtuais = new ArrayList<>(equipaDao.obterTodas());

        for (int i = 0; i < equipasRemotas.length(); i++) {
            JSONObject obj = equipasRemotas.getJSONObject(i);
            int idEqRem = obj.optInt("id_equipa", -1);
            String nome = obj.optString("nome", "").trim();
            if (idEqRem <= 0 || nome.isEmpty()) continue;

            if (!equipasPermitidasRemotas.isEmpty() && !equipasPermitidasRemotas.contains(idEqRem)) {
                continue;
            }

            Equipa encontrada = null;
            for (Equipa e : equipasLocaisAtuais) {
                if (nome.equalsIgnoreCase(e.nome)) {
                    encontrada = e;
                    break;
                }
            }
            if (encontrada == null) {
                for (Equipa e : equipasLocaisAtuais) {
                    if (e.idEquipa == idEqRem) {
                        encontrada = e;
                        break;
                    }
                }
            }
            if (encontrada == null && idUtilizadorAtivo != -1) {
                List<Equipa> doUser = equipaDao.obterPorUtilizador(idUtilizadorAtivo);
                Set<String> nomesRemotosPermitidos = new HashSet<>();
                for (int j = 0; j < equipasRemotas.length(); j++) {
                    JSONObject rObj = equipasRemotas.getJSONObject(j);
                    if (equipasPermitidasRemotas.isEmpty() || equipasPermitidasRemotas.contains(rObj.optInt("id_equipa", -1))) {
                        String nRem = rObj.optString("nome", "").trim();
                        if (!nRem.isEmpty()) {
                            nomesRemotosPermitidos.add(nRem.toLowerCase(Locale.ROOT));
                        }
                    }
                }
                for (Equipa e : doUser) {
                    if (e.nome != null && !nomesRemotosPermitidos.contains(e.nome.trim().toLowerCase(Locale.ROOT))
                            && !mapaRemotoParaLocal.containsValue(e.idEquipa)) {
                        encontrada = e;
                        break;
                    }
                }
            }

            if (encontrada == null) {
                long idInserido = equipaDao.inserir(new Equipa(nome));
                if (idInserido > 0) {
                    encontrada = equipaDao.obterPorId((int) idInserido);
                    if (encontrada != null) {
                        equipasLocaisAtuais.add(encontrada);
                    }
                }
            } else if (!nome.equals(encontrada.nome)) {
                equipaDao.atualizarNome(encontrada.idEquipa, nome);
                encontrada.nome = nome;
            }

            if (encontrada != null) {
                mapaRemotoParaLocal.put(idEqRem, encontrada.idEquipa);
                if (idUtilizadorAtivo != -1) {
                    equipaDao.adicionarMembro(new MembroEquipa(idUtilizadorAtivo, encontrada.idEquipa));
                }
            }
        }

        for (int i = 0; i < membrosRemotos.length(); i++) {
            JSONObject mObj = membrosRemotos.getJSONObject(i);
            int idEqRem = mObj.optInt("id_equipa", -1);
            Integer idEqLocal = mapaRemotoParaLocal.get(idEqRem);
            if (idEqLocal == null || idEqLocal <= 0) {
                String nomeEqRem = encontrarNomeEquipaRemota(equipasRemotas, idEqRem);
                if (!nomeEqRem.isEmpty()) {
                    for (Equipa e : equipaDao.obterTodas()) {
                        if (nomeEqRem.equalsIgnoreCase(e.nome)) {
                            idEqLocal = e.idEquipa;
                            break;
                        }
                    }
                }
            }
            if (idEqLocal == null || idEqLocal <= 0) {
                continue;
            }

            String idUserRem = mObj.optString("id_utilizador", "").trim();
            String emailRem = limparEmailJson(mObj, "email");
            if (emailRem.isEmpty() && !idUserRem.isEmpty()) {
                emailRem = emailPorUuid.getOrDefault(idUserRem.toLowerCase(Locale.ROOT), "");
            }
            if (!emailValido(emailRem)) {
                continue;
            }

            boolean ehUtilizadorAtual = (uuidAtual != null && !uuidAtual.isEmpty()
                    && !idUserRem.isEmpty() && uuidAtual.equalsIgnoreCase(idUserRem))
                    || (emailAtual != null && !emailAtual.isEmpty()
                    && emailAtual.equalsIgnoreCase(emailRem));

            if (ehUtilizadorAtual && idUtilizadorAtivo != -1) {
                equipaDao.adicionarMembro(new MembroEquipa(idUtilizadorAtivo, idEqLocal));
            } else {
                Utilizador membroLocal = utilizadorDao.obterPorEmail(emailRem);
                int idMembroLocal;
                if (membroLocal == null) {
                    long ins = utilizadorDao.inserir(new Utilizador(emailRem, ""));
                    idMembroLocal = (int) ins;
                } else {
                    idMembroLocal = membroLocal.idUtilizador;
                }
                if (idMembroLocal > 0) {
                    equipaDao.adicionarMembro(new MembroEquipa(idMembroLocal, idEqLocal));
                }
            }
        }
    }

    private int encontrarIdEquipaRemotaPorNome(JSONArray equipasRemotas, String nomeEquipa) throws Exception {
        for (int i = 0; i < equipasRemotas.length(); i++) {
            JSONObject o = equipasRemotas.getJSONObject(i);
            if (nomeEquipa.equalsIgnoreCase(o.optString("nome", "").trim())) {
                return o.optInt("id_equipa", -1);
            }
        }
        return -1;
    }

    private int encontrarIdEquipaRemotaPorId(JSONArray equipasRemotas, int idEquipa) throws Exception {
        for (int i = 0; i < equipasRemotas.length(); i++) {
            JSONObject o = equipasRemotas.getJSONObject(i);
            if (o.optInt("id_equipa", -1) == idEquipa) {
                return idEquipa;
            }
        }
        return -1;
    }

    private JSONObject obterUserAuthSupabase(String bearerToken) throws Exception {
        URL url = new URL(SUPABASE_URL + "/auth/v1/user");
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        conn.setRequestMethod("GET");
        conn.setRequestProperty("apikey", SUPABASE_ANON_KEY);
        conn.setRequestProperty("Authorization", "Bearer " + bearerToken);
        int code = conn.getResponseCode();
        String corpo = lerResposta(conn, code);
        conn.disconnect();
        if (code < 200 || code >= 300) {
            throw new Exception("HTTP " + code + " (/auth/v1/user): " + corpo);
        }
        return new JSONObject(corpo);
    }

    private void sincronizarProjetos() throws Exception {
        ProjetoDao projetoDao = db.projetoDao();
        EquipaDao equipaDao = db.equipaDao();
        JSONArray equipasRemotas = get("equipa", "select=id_equipa,nome");
        JSONArray projetosRemotos = get("projeto", "select=id_projeto,id_equipa,nome,data_entrega&order=id_projeto.asc");

        List<Equipa> equipasLocais = equipaDao.obterTodas();
        List<Projeto> projetosLocais = new ArrayList<>(projetoDao.obterTodos());

        for (int i = 0; i < projetosRemotos.length(); i++) {
            JSONObject pObj = projetosRemotos.getJSONObject(i);
            String nomeProjeto = pObj.optString("nome", "").trim();
            if (nomeProjeto.isEmpty()) continue;

            int idProjetoRemoto = pObj.optInt("id_projeto", -1);
            int idEquipaRemota = pObj.optInt("id_equipa", -1);
            String nomeEquipaRemota = encontrarNomeEquipaRemota(equipasRemotas, idEquipaRemota);
            int idEquipaLocal = encontrarIdEquipaLocal(equipasLocais, nomeEquipaRemota, idEquipaRemota);
            if (idEquipaLocal <= 0) continue;

            long dataEntregaMs = parseDataEntrega(pObj.optString("data_entrega", ""));

            Projeto existente = null;
            for (Projeto p : projetosLocais) {
                if (p.idEquipa == idEquipaLocal && nomeProjeto.equalsIgnoreCase(p.nome)) {
                    existente = p;
                    break;
                }
            }
            if (existente == null && idProjetoRemoto > 0) {
                for (Projeto p : projetosLocais) {
                    if (p.idEquipa == idEquipaLocal && p.idProjeto == idProjetoRemoto) {
                        existente = p;
                        break;
                    }
                }
            }
            if (existente == null) {
                List<Projeto> daEquipa = new ArrayList<>();
                for (Projeto p : projetosLocais) {
                    if (p.idEquipa == idEquipaLocal) {
                        daEquipa.add(p);
                    }
                }
                List<JSONObject> remotosDaEquipa = new ArrayList<>();
                for (int j = 0; j < projetosRemotos.length(); j++) {
                    JSONObject r = projetosRemotos.getJSONObject(j);
                    if (r.optInt("id_equipa", -1) == idEquipaRemota) {
                        remotosDaEquipa.add(r);
                    }
                }
                if (daEquipa.size() == 1 && remotosDaEquipa.size() == 1) {
                    existente = daEquipa.get(0);
                }
            }

            if (existente == null) {
                Projeto novo = new Projeto(idEquipaLocal, nomeProjeto);
                novo.dataEntrega = dataEntregaMs;
                long novoId = projetoDao.inserir(novo);
                if (novoId > 0) {
                    novo.idProjeto = (int) novoId;
                    projetosLocais.add(novo);
                }
            } else {
                if (!nomeProjeto.equals(existente.nome)) {
                    projetoDao.atualizarNomeProjeto(existente.idProjeto, nomeProjeto);
                    existente.nome = nomeProjeto;
                }
                if (dataEntregaMs > 0 && existente.dataEntrega != dataEntregaMs) {
                    projetoDao.atualizarDataEntrega(existente.idProjeto, dataEntregaMs);
                    existente.dataEntrega = dataEntregaMs;
                }
            }
        }
    }

    private void sincronizarItens() throws Exception {
        ItemDao itemDao = db.itemDao();
        ProjetoDao projetoDao = db.projetoDao();
        JSONArray projetosRemotos = get("projeto", "select=id_projeto,nome");
        JSONArray itensRemotos = get("item", "select=id_item,id_projeto,conteudo,concluido");

        List<Projeto> projetosLocais = projetoDao.obterTodos();

        for (int i = 0; i < itensRemotos.length(); i++) {
            JSONObject itemObj = itensRemotos.getJSONObject(i);
            String conteudo = itemObj.optString("conteudo", "").trim();
            if (conteudo.isEmpty()) continue;

            boolean concluido = itemObj.optBoolean("concluido", false);
            int idProjetoRemoto = itemObj.optInt("id_projeto", -1);
            String nomeProjetoRemoto = encontrarNomeProjetoRemoto(projetosRemotos, idProjetoRemoto);
            int idProjetoLocal = encontrarIdProjetoLocal(projetosLocais, nomeProjetoRemoto, idProjetoRemoto);
            if (idProjetoLocal <= 0) continue;

            List<Item> itensLocais = itemDao.obterPorProjeto(idProjetoLocal);
            Item existente = null;
            for (Item it : itensLocais) {
                if (conteudo.equalsIgnoreCase(it.conteudo)) {
                    existente = it;
                    break;
                }
            }

            if (existente == null) {
                itemDao.inserir(new Item(idProjetoLocal, conteudo, concluido));
            } else if (existente.concluido != concluido) {
                itemDao.atualizarConcluido(existente.idItem, concluido);
            }
        }
    }

    private void sincronizarAssociacoesProjeto() throws Exception {
        ProjetoDao projetoDao = db.projetoDao();
        MoldeDao moldeDao = db.moldeDao();
        TecidoDao tecidoDao = db.tecidoDao();
        CorDao corDao = db.corDao();

        JSONArray projetosRemotos = get("projeto", "select=id_projeto,nome");
        JSONArray moldesRemotos = get("molde", "select=id_molde,path_documento_pdf");
        JSONArray tecidosRemotos = get("tecido", "select=id_tecido,nome");
        JSONArray coresRemotas = get("cor", "select=id_cor,codigo_hex");

        List<Projeto> projetosLocais = projetoDao.obterTodos();
        List<Molde> moldesLocais = moldeDao.obterTodos();
        List<Tecido> tecidosLocais = tecidoDao.obterTodos();
        List<Cor> coresLocais = corDao.obterTodas();

        JSONArray mpArray = get("molde_projeto", "select=id_molde,id_projeto");
        Set<String> paresMoldeRemotos = new HashSet<>();
        for (int i = 0; i < mpArray.length(); i++) {
            JSONObject r = mpArray.getJSONObject(i);
            int idProjLocal = encontrarIdProjetoLocal(
                    projetosLocais,
                    encontrarNomeProjetoRemoto(projetosRemotos, r.optInt("id_projeto", -1)),
                    r.optInt("id_projeto", -1)
            );
            String pdfRemoto = encontrarCampoRemoto(moldesRemotos, "id_molde", r.optInt("id_molde", -1), "path_documento_pdf");
            int idMoldeLocal = -1;
            for (Molde m : moldesLocais) {
                if (!pdfRemoto.isEmpty() && pdfRemoto.equalsIgnoreCase(m.pathDocumentoPDF)) {
                    idMoldeLocal = m.idMolde;
                    break;
                }
            }
            if (idProjLocal > 0 && idMoldeLocal > 0) {
                projetoDao.adicionarMolde(new MoldeProjeto(idMoldeLocal, idProjLocal));
                paresMoldeRemotos.add(idProjLocal + ":" + idMoldeLocal);
            }
        }
        for (Projeto proj : projetosLocais) {
            List<Molde> atuais = projetoDao.obterMoldes(proj.idProjeto);
            if (atuais != null) {
                for (Molde m : atuais) {
                    if (!paresMoldeRemotos.contains(proj.idProjeto + ":" + m.idMolde)) {
                        projetoDao.removerMolde(m.idMolde, proj.idProjeto);
                    }
                }
            }
        }

        JSONArray tpArray = get("tecido_projeto", "select=id_tecido,id_projeto");
        Set<String> paresTecidoRemotos = new HashSet<>();
        for (int i = 0; i < tpArray.length(); i++) {
            JSONObject r = tpArray.getJSONObject(i);
            int idProjLocal = encontrarIdProjetoLocal(
                    projetosLocais,
                    encontrarNomeProjetoRemoto(projetosRemotos, r.optInt("id_projeto", -1)),
                    r.optInt("id_projeto", -1)
            );
            String nomeTecidoRemoto = encontrarCampoRemoto(tecidosRemotos, "id_tecido", r.optInt("id_tecido", -1), "nome");
            int idTecidoLocal = -1;
            for (Tecido t : tecidosLocais) {
                if (!nomeTecidoRemoto.isEmpty() && nomeTecidoRemoto.equalsIgnoreCase(t.nome)) {
                    idTecidoLocal = t.idTecido;
                    break;
                }
            }
            if (idProjLocal > 0 && idTecidoLocal > 0) {
                projetoDao.adicionarTecido(new TecidoProjeto(idTecidoLocal, idProjLocal));
                paresTecidoRemotos.add(idProjLocal + ":" + idTecidoLocal);
            }
        }
        for (Projeto proj : projetosLocais) {
            List<Tecido> atuais = projetoDao.obterTecidos(proj.idProjeto);
            if (atuais != null) {
                for (Tecido t : atuais) {
                    if (!paresTecidoRemotos.contains(proj.idProjeto + ":" + t.idTecido)) {
                        projetoDao.removerTecido(t.idTecido, proj.idProjeto);
                    }
                }
            }
        }

        JSONArray cpArray = get("cor_projeto", "select=id_cor,id_projeto");
        Set<String> paresCorRemotos = new HashSet<>();
        for (int i = 0; i < cpArray.length(); i++) {
            JSONObject r = cpArray.getJSONObject(i);
            int idProjLocal = encontrarIdProjetoLocal(
                    projetosLocais,
                    encontrarNomeProjetoRemoto(projetosRemotos, r.optInt("id_projeto", -1)),
                    r.optInt("id_projeto", -1)
            );
            String hexRemoto = encontrarCampoRemoto(coresRemotas, "id_cor", r.optInt("id_cor", -1), "codigo_hex");
            int idCorLocal = -1;
            for (Cor c : coresLocais) {
                if (!hexRemoto.isEmpty() && hexRemoto.equalsIgnoreCase(c.codigoHex)) {
                    idCorLocal = c.idCor;
                    break;
                }
            }
            if (idProjLocal > 0 && idCorLocal > 0) {
                projetoDao.adicionarCor(new CorProjeto(idCorLocal, idProjLocal));
                paresCorRemotos.add(idProjLocal + ":" + idCorLocal);
            }
        }
        for (Projeto proj : projetosLocais) {
            List<Cor> atuais = projetoDao.obterCores(proj.idProjeto);
            if (atuais != null) {
                for (Cor c : atuais) {
                    if (!paresCorRemotos.contains(proj.idProjeto + ":" + c.idCor)) {
                        projetoDao.removerCor(c.idCor, proj.idProjeto);
                    }
                }
            }
        }
    }

    /**
     * Associa/desassocia e, se não houver rede ou o envio falhar, guarda na fila.
     * (Antes, MoldeActivity/TecidoActivity/CirculoCoresActivity perdiam a associação
     * quando estavam offline, e o pull seguinte removia-a localmente.)
     */
    public void alterarAssociacaoOuEnfileirar(
            boolean adicionar, int idProjetoLocal, String tabela, String colunaFilho, String chave) {
        if (chave == null || chave.trim().isEmpty()) return;
        String k = chave.trim();
        if (!temInternet()) {
            filaPendentes.adicionarAssociacaoPendente(adicionar, idProjetoLocal, tabela, colunaFilho, k);
            return;
        }
        try {
            alterarAssociacaoDiretoSupabase(adicionar, idProjetoLocal, tabela, colunaFilho, k);
        } catch (Exception e) {
            Log.e(TAG, "Erro em " + tabela + "; a enfileirar: " + e.getMessage(), e);
            filaPendentes.adicionarAssociacaoPendente(adicionar, idProjetoLocal, tabela, colunaFilho, k);
        }
    }

    private String formatarDataIso(long millis) {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        return sdf.format(new Date(millis));
    }

    /** Envia nome + data de entrega actuais (lidos do Room) de um projeto; cria-o se não existir. */
    public void atualizarProjetoDiretoSupabase(int idProjetoLocal, String nomeAntigo) throws Exception {
        LOCK.lock();
        try {
            Projeto p = db.projetoDao().obterPorId(idProjetoLocal);
            if (p == null || p.nome == null || p.nome.trim().isEmpty()) return;
            String nomeAtual = p.nome.trim();
            String antigoLimpo = nomeAntigo != null ? nomeAntigo.trim() : "";

            int idEquipaRemoto = resolverIdEquipaRemotoPorLocal(p.idEquipa);
            if (idEquipaRemoto <= 0) {
                Equipa eLocal = db.equipaDao().obterPorId(p.idEquipa);
                if (eLocal != null && eLocal.nome != null && !eLocal.nome.trim().isEmpty()) {
                    enviarEquipaDiretoSupabase(eLocal.nome.trim());
                    idEquipaRemoto = resolverIdEquipaRemotoPorLocal(p.idEquipa);
                }
            }
            if (idEquipaRemoto <= 0) {
                throw new Exception("id_equipa remoto não encontrado para idLocal=" + p.idEquipa);
            }

            // Procura só dentro da equipa (antes procurava o nome em TODAS as equipas)
            JSONArray remotos = get("projeto", "select=id_projeto,nome&id_equipa=eq." + idEquipaRemoto);
            int idRemoto = -1;
            for (int i = 0; i < remotos.length() && idRemoto <= 0; i++) {
                JSONObject o = remotos.getJSONObject(i);
                if (nomeAtual.equalsIgnoreCase(o.optString("nome", "").trim())) {
                    idRemoto = o.optInt("id_projeto", -1);
                }
            }
            if (idRemoto <= 0 && !antigoLimpo.isEmpty()) {
                for (int i = 0; i < remotos.length() && idRemoto <= 0; i++) {
                    JSONObject o = remotos.getJSONObject(i);
                    if (antigoLimpo.equalsIgnoreCase(o.optString("nome", "").trim())) {
                        idRemoto = o.optInt("id_projeto", -1);
                    }
                }
            }

            JSONObject body = new JSONObject();
            body.put("nome", nomeAtual);
            if (p.dataEntrega > 0) {
                body.put("data_entrega", formatarDataIso(p.dataEntrega));
            }
            if (idRemoto > 0) {
                patch("projeto", "id_projeto=eq." + idRemoto, body);
            } else {
                body.put("id_equipa", idEquipaRemoto); // ID REMOTO da equipa (antes enviava o ID local)
                post("projeto", body);
            }
        } finally {
            LOCK.unlock();
        }
    }

    /**
     * Envia o favorito de um tecido (chave = nome), molde (chave = path_documento_pdf)
     * ou cor (chave = codigo_hex).
     */
    public void atualizarFavoritoDiretoSupabase(String tabela, String chave, boolean favorito) throws Exception {
        if (tabela == null || chave == null || chave.trim().isEmpty()) return;
        LOCK.lock();
        try {
            String assoc;
            String colunaId;
            switch (tabela) {
                case "tecido": assoc = "tecido_projeto"; colunaId = "id_tecido"; break;
                case "molde":  assoc = "molde_projeto";  colunaId = "id_molde";  break;
                case "cor":    assoc = "cor_projeto";    colunaId = "id_cor";    break;
                default:
                    Log.w(TAG, "Tabela desconhecida para favorito: " + tabela);
                    return;
            }
            int idRemoto = resolverIdFilhoRemoto(assoc, chave.trim());
            if (idRemoto <= 0) {
                Log.w(TAG, "Favorito: registo remoto não encontrado em " + tabela + " (" + chave + ")");
                return;
            }
            JSONObject body = new JSONObject();
            body.put("favorito", favorito);
            patch(tabela, colunaId + "=eq." + idRemoto, body);
        } finally {
            LOCK.unlock();
        }
    }

    private int resolverIdEquipaRemotoPorLocal(int idEquipaLocal) throws Exception {
        Equipa eLocal = db.equipaDao().obterPorId(idEquipaLocal);
        JSONArray remotos = get("equipa", "select=id_equipa,nome");
        if (eLocal != null && eLocal.nome != null && !eLocal.nome.trim().isEmpty()) {
            for (int i = 0; i < remotos.length(); i++) {
                JSONObject o = remotos.getJSONObject(i);
                if (eLocal.nome.trim().equalsIgnoreCase(o.optString("nome", "").trim())) {
                    return o.optInt("id_equipa", -1);
                }
            }
        }
        for (int i = 0; i < remotos.length(); i++) {
            JSONObject o = remotos.getJSONObject(i);
            if (o.optInt("id_equipa", -1) == idEquipaLocal) {
                return idEquipaLocal;
            }
        }
        return -1;
    }

    private int resolverIdProjetoRemoto(int idProjetoLocal) throws Exception {
        Projeto pLocal = db.projetoDao().obterPorId(idProjetoLocal);
        JSONArray remotos = get("projeto", "select=id_projeto,nome");
        if (pLocal != null && pLocal.nome != null && !pLocal.nome.trim().isEmpty()) {
            for (int i = 0; i < remotos.length(); i++) {
                JSONObject o = remotos.getJSONObject(i);
                if (pLocal.nome.trim().equalsIgnoreCase(o.optString("nome", "").trim())) {
                    return o.optInt("id_projeto", -1);
                }
            }
        }
        for (int i = 0; i < remotos.length(); i++) {
            JSONObject o = remotos.getJSONObject(i);
            if (o.optInt("id_projeto", -1) == idProjetoLocal) {
                return idProjetoLocal;
            }
        }
        return -1;
    }

    private int resolverIdFilhoRemoto(String tabelaAssociacao, String chaveLocal) throws Exception {
        if ("molde_projeto".equals(tabelaAssociacao)) {
            JSONArray moldes = get("molde", "select=id_molde,path_documento_pdf");
            for (int i = 0; i < moldes.length(); i++) {
                JSONObject m = moldes.getJSONObject(i);
                if (chaveLocal.equalsIgnoreCase(m.optString("path_documento_pdf", "").trim())) {
                    return m.optInt("id_molde", -1);
                }
            }
        } else if ("tecido_projeto".equals(tabelaAssociacao)) {
            JSONArray tecidos = get("tecido", "select=id_tecido,nome");
            for (int i = 0; i < tecidos.length(); i++) {
                JSONObject t = tecidos.getJSONObject(i);
                if (chaveLocal.equalsIgnoreCase(t.optString("nome", "").trim())) {
                    return t.optInt("id_tecido", -1);
                }
            }
        } else if ("cor_projeto".equals(tabelaAssociacao)) {
            JSONArray cores = get("cor", "select=id_cor,codigo_hex");
            for (int i = 0; i < cores.length(); i++) {
                JSONObject c = cores.getJSONObject(i);
                if (chaveLocal.equalsIgnoreCase(c.optString("codigo_hex", "").trim())) {
                    return c.optInt("id_cor", -1);
                }
            }
        }
        return -1;
    }

    private String encontrarNomeEquipaRemota(JSONArray equipasRemotas, int idEquipaRemota) throws Exception {
        for (int i = 0; i < equipasRemotas.length(); i++) {
            JSONObject o = equipasRemotas.getJSONObject(i);
            if (o.optInt("id_equipa", -1) == idEquipaRemota) {
                return o.optString("nome", "").trim();
            }
        }
        return "";
    }

    private int encontrarIdEquipaLocal(List<Equipa> equipasLocais, String nomeEquipa, int idFallback) {
        if (!nomeEquipa.isEmpty()) {
            for (Equipa e : equipasLocais) {
                if (nomeEquipa.equalsIgnoreCase(e.nome)) {
                    return e.idEquipa;
                }
            }
        }
        for (Equipa e : equipasLocais) {
            if (e.idEquipa == idFallback) {
                return e.idEquipa;
            }
        }
        return -1;
    }

    private String encontrarNomeProjetoRemoto(JSONArray projetosRemotos, int idProjetoRemoto) throws Exception {
        for (int i = 0; i < projetosRemotos.length(); i++) {
            JSONObject o = projetosRemotos.getJSONObject(i);
            if (o.optInt("id_projeto", -1) == idProjetoRemoto) {
                return o.optString("nome", "").trim();
            }
        }
        return "";
    }

    private int encontrarIdProjetoLocal(List<Projeto> projetosLocais, String nomeProjeto, int idFallback) {
        if (!nomeProjeto.isEmpty()) {
            for (Projeto p : projetosLocais) {
                if (nomeProjeto.equalsIgnoreCase(p.nome)) {
                    return p.idProjeto;
                }
            }
        }
        for (Projeto p : projetosLocais) {
            if (p.idProjeto == idFallback) {
                return p.idProjeto;
            }
        }
        return -1;
    }

    private String encontrarCampoRemoto(JSONArray lista, String chaveId, int idBuscado, String campoValor) throws Exception {
        for (int i = 0; i < lista.length(); i++) {
            JSONObject o = lista.getJSONObject(i);
            if (o.optInt(chaveId, -1) == idBuscado) {
                return o.optString(campoValor, "").trim();
            }
        }
        return "";
    }

    private long parseDataEntrega(String dataIso) {
        if (dataIso == null || dataIso.trim().isEmpty() || "null".equalsIgnoreCase(dataIso.trim())) {
            return 0L;
        }
        try {
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date d = sdf.parse(dataIso.trim());
            return d != null ? d.getTime() : 0L;
        } catch (Exception e) {
            return 0L;
        }
    }

    private boolean iguais(String a, String b) {
        String s1 = a == null ? "" : a.trim();
        String s2 = b == null ? "" : b.trim();
        return s1.equalsIgnoreCase(s2);
    }

    private String encode(String valor) throws Exception {
        return URLEncoder.encode(valor != null ? valor : "", StandardCharsets.UTF_8.name());
    }

    private JSONArray get(String tabela, String query) throws Exception {
        String endpoint = SUPABASE_URL + "/rest/v1/" + tabela + (query != null && !query.isEmpty() ? "?" + query : "");
        return new JSONArray(executarComSessao("GET", endpoint, null));
    }

    private JSONArray getComToken(String tabela, String query, String bearer) throws Exception {
        String endpoint = SUPABASE_URL + "/rest/v1/" + tabela + (query != null && !query.isEmpty() ? "?" + query : "");
        return new JSONArray(executarRequisicao("GET", endpoint, null, bearer));
    }

    public void post(String tabela, JSONObject payload) throws Exception {
        executarComSessao("POST", SUPABASE_URL + "/rest/v1/" + tabela, payload.toString());
    }

    public void patch(String tabela, String query, JSONObject payload) throws Exception {
        String endpoint = SUPABASE_URL + "/rest/v1/" + tabela + (query != null && !query.isEmpty() ? "?" + query : "");
        executarComSessao("PATCH", endpoint, payload.toString());
    }

    public void delete(String tabela, String query) throws Exception {
        String endpoint = SUPABASE_URL + "/rest/v1/" + tabela + (query != null && !query.isEmpty() ? "?" + query : "");
        executarComSessao("DELETE", endpoint, null);
    }

    /**
     * Executa o pedido com o token do utilizador autenticado (renovado se necessário).
     * Se o servidor rejeitar o token (401) repete uma vez com a chave anónima.
     */
    private String executarComSessao(String metodo, String endpoint, String bodyJson) throws Exception {
        String token = obterTokenSessaoOuAnon();
        try {
            return executarRequisicao(metodo, endpoint, bodyJson, token);
        } catch (Exception e) {
            String m = e.getMessage() != null ? e.getMessage() : "";
            if (!SUPABASE_ANON_KEY.equals(token) && m.startsWith("HTTP 401")) {
                Log.w(TAG, "Token de sessão rejeitado (401); a repetir com a chave anónima.");
                return executarRequisicao(metodo, endpoint, bodyJson, SUPABASE_ANON_KEY);
            }
            throw e;
        }
    }

    private String executarRequisicao(String metodo, String endpoint, String bodyJson, String bearer) throws Exception {
        Request.Builder rb = new Request.Builder()
                .url(endpoint)
                .header("apikey", SUPABASE_ANON_KEY)
                .header("Authorization", "Bearer " + bearer)
                .header("Accept", "application/json");

        RequestBody corpoReq = bodyJson != null ? RequestBody.create(bodyJson, JSON_MEDIA) : null;
        switch (metodo) {
            case "POST":
                rb.header("Prefer", "return=minimal");
                rb.post(corpoReq != null ? corpoReq : RequestBody.create("", JSON_MEDIA));
                break;
            case "PATCH":
                // return=representation devolve as linhas afectadas -> permite detectar "0 linhas"
                rb.header("Prefer", "return=representation");
                rb.patch(corpoReq != null ? corpoReq : RequestBody.create("{}", JSON_MEDIA));
                break;
            case "DELETE":
                rb.header("Prefer", "return=representation");
                rb.delete();
                break;
            default:
                rb.get();
                break;
        }

        try (Response resp = HTTP.newCall(rb.build()).execute()) {
            int code = resp.code();
            String corpo = resp.body() != null ? resp.body().string() : "";
            if (code < 200 || code >= 300) {
                throw new Exception("HTTP " + code + " (" + metodo + " " + endpoint + "): " + corpo);
            }
            if (("PATCH".equals(metodo) || "DELETE".equals(metodo)) && corpo.trim().equals("[]")) {
                if ("PATCH".equals(metodo)) {
                    // Antes isto passava por sucesso (204) mesmo sem alterar nada.
                    throw new Exception("HTTP 404 (" + metodo + " " + endpoint
                            + "): 0 linhas afectadas (registo inexistente ou bloqueado por RLS)");
                }
                Log.w(TAG, "DELETE não afectou nenhuma linha (já não existia ou RLS): " + endpoint);
            }
            return corpo;
        }
    }

    private String lerResposta(HttpURLConnection conn, int code) throws IOException {
        InputStream is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String linha;
            while ((linha = br.readLine()) != null) {
                sb.append(linha);
            }
        }
        return sb.toString();
    }
}