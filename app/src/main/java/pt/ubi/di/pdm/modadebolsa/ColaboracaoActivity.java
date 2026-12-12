package pt.ubi.di.pdm.modadebolsa;

import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.Log;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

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
import java.util.List;

import pt.ubi.di.pdm.modadebolsa.data.AppDatabase;
import pt.ubi.di.pdm.modadebolsa.data.Equipa;
import pt.ubi.di.pdm.modadebolsa.data.Utilizador;
import pt.ubi.di.pdm.modadebolsa.data.repository.DatabaseExecutor;
import pt.ubi.di.pdm.modadebolsa.data.repository.EquipaRepository;
import pt.ubi.di.pdm.modadebolsa.data.repository.RepositoryProvider;
import pt.ubi.di.pdm.modadebolsa.databinding.ActivityColaboracaoBinding;
import pt.ubi.di.pdm.modadebolsa.ui.EquipaAdapter;
import pt.ubi.di.pdm.modadebolsa.ui.NavegacaoInferior;

public class ColaboracaoActivity extends AppCompatActivity {

    private static final String TAG = "ModaConvite";
    private static final long INTERVALO_SYNC_MS = 4000L;

    private static final String SUPABASE_URL = "https://vjqvzvoijendzefjpfbp.supabase.co";
    private static final String SUPABASE_ANON_KEY = "sb_publishable_TTBDalIlfgb0pzXIq5Bnrw_eXrnQgM6";

    public static final String EXTRA_ID_EQUIPA = "idEquipa";
    public static final String EXTRA_NOME_EQUIPA = "nomeEquipa";

    private @NonNull ActivityColaboracaoBinding binding;

    private EquipaRepository equipaRepository;
    private SupabaseAuth supabaseAuth;
    private SessaoManager sessaoManager;
    private FilaPendentes filaPendentes;
    private SincronizadorSupabase sincronizadorSupabase;
    private EquipaAdapter adapter;
    private int idUtilizador;

    private final Handler syncHandler = new Handler(Looper.getMainLooper());
    private boolean syncAtivo = false;

    private final Runnable syncRunnable = new Runnable() {
        @Override
        public void run() {
            if (!syncAtivo || isFinishing() || isDestroyed()) {
                return;
            }
            sincronizarEquipasComSupabase();
            syncHandler.postDelayed(this, INTERVALO_SYNC_MS);
        }
    };

    public static class DadosConvite {
        public final int idEquipa;
        public final String nomeEquipa;

        public DadosConvite(int idEquipa, String nomeEquipa) {
            this.idEquipa = idEquipa;
            this.nomeEquipa = nomeEquipa;
        }
    }

    public static DadosConvite interpretarConvite(String entrada) {
        if (entrada == null) return null;
        String texto = entrada.trim();
        if (texto.isEmpty()) return null;

        if (texto.matches("\\d+")) {
            int id = Integer.parseInt(texto);
            return id > 0 ? new DadosConvite(id, "") : null;
        }

        Uri uri = Uri.parse(texto);
        String equipaParam = uri.getQueryParameter("equipa");
        if (equipaParam != null && equipaParam.matches("\\d+")) {
            int id = Integer.parseInt(equipaParam);
            if (id > 0) {
                String nomeParam = uri.getQueryParameter("nome");
                return new DadosConvite(id, nomeParam != null ? nomeParam.trim() : "");
            }
        }

        return null;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityColaboracaoBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        supabaseAuth = new SupabaseAuth(this);
        sessaoManager = new SessaoManager(this);
        filaPendentes = new FilaPendentes(this);
        sincronizadorSupabase = new SincronizadorSupabase(this);

        NavegacaoInferior.configurar(this, binding.bottomNav, R.id.nav_colaboracao);
        binding.ivLogoTop.setOnClickListener(v -> NavegacaoInferior.irParaInicio(this));

        equipaRepository = new RepositoryProvider(this).getEquipaRepository();
        idUtilizador = sessaoManager.obterUtilizadorAtivo();

        adapter = new EquipaAdapter(
                equipa -> {
                    Intent i = new Intent(this, ListaProjetosActivity.class);
                    i.putExtra(EXTRA_ID_EQUIPA, equipa.idEquipa);
                    i.putExtra(EXTRA_NOME_EQUIPA, equipa.nome);
                    startActivity(i);

                    overridePendingTransition(
                            R.anim.slide_in_right,
                            R.anim.slide_out_left
                    );
                },
                new EquipaAdapter.OnEquipaMenuListener() {
                    @Override
                    public void onEditar(Equipa equipa) {
                        mostrarDialogoEditarEquipa(equipa);
                    }

                    @Override
                    public void onEliminar(Equipa equipa) {
                        confirmarEliminarEquipa(equipa);
                    }
                }
        );

        binding.rvEquipas.setAdapter(adapter);
        binding.fabNovaEquipa.setOnClickListener(v -> mostrarDialogoNovaEquipa());
        binding.btnColarConvite.setOnClickListener(v -> mostrarDialogoConvite());
        binding.fabLogout.setOnClickListener(v -> confirmarLogout());

        processarLinkConvite(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        processarLinkConvite(intent);
    }

    @Override
    protected void onStart() {
        super.onStart();
        syncAtivo = true;
        syncHandler.removeCallbacks(syncRunnable);
        syncHandler.postDelayed(syncRunnable, INTERVALO_SYNC_MS);
    }

    @Override
    protected void onStop() {
        syncAtivo = false;
        syncHandler.removeCallbacks(syncRunnable);
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        idUtilizador = sessaoManager.obterUtilizadorAtivo();
        carregarEquipas();
        sincronizarEquipasComSupabase();

        sincronizadorSupabase.sincronizarTudo((sucesso, detalhe) -> {
            if (!isFinishing() && !isDestroyed()) {
                runOnUiThread(() -> {
                    idUtilizador = sessaoManager.obterUtilizadorAtivo();
                    carregarEquipas();
                });
            }
        });
    }

    private void mostrarDialogoConvite() {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint("Cola o link da equipa");

        new AlertDialog.Builder(this)
                .setTitle("Entrar com convite")
                .setMessage("Cola o convite da equipa.")
                .setView(envolver(input))
                .setPositiveButton("Entrar", (dialog, which) -> {
                    DadosConvite dados = interpretarConvite(input.getText().toString());
                    if (dados == null) {
                        Toast.makeText(this, "Convite inválido.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String nomeEquipa = !dados.nomeEquipa.isEmpty()
                            ? dados.nomeEquipa
                            : "Equipa #" + dados.idEquipa;
                    executarAceitacaoConvite(dados.idEquipa, nomeEquipa);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void processarLinkConvite(Intent intent) {
        if (intent == null || intent.getData() == null) {
            return;
        }

        Uri uri = intent.getData();
        if (!"modadebolsa".equalsIgnoreCase(uri.getScheme())
                || !"convite".equalsIgnoreCase(uri.getHost())) {
            return;
        }

        intent.setData(null);

        if (sessaoManager != null) {
            idUtilizador = sessaoManager.obterUtilizadorAtivo();
        }

        String paramEquipa = uri.getQueryParameter("equipa");
        String nomeParam = uri.getQueryParameter("nome");

        final int idEquipaConvite;
        try {
            idEquipaConvite = paramEquipa != null ? Integer.parseInt(paramEquipa.trim()) : -1;
        } catch (NumberFormatException e) {
            Toast.makeText(this, "Link de convite inválido.", Toast.LENGTH_SHORT).show();
            return;
        }

        if (idEquipaConvite <= 0) {
            Toast.makeText(this, "Equipa do convite inválida.", Toast.LENGTH_SHORT).show();
            return;
        }

        final String nomeEquipaConvite = (nomeParam != null && !nomeParam.trim().isEmpty())
                ? nomeParam.trim()
                : "Equipa #" + idEquipaConvite;

        new AlertDialog.Builder(this)
                .setTitle("Convite de equipa")
                .setMessage("Foste convidado para a equipa \"" + nomeEquipaConvite + "\". Queres aceitar o convite?")
                .setPositiveButton("Aceitar convite", (dialog, which) -> executarAceitacaoConvite(idEquipaConvite, nomeEquipaConvite))
                .setNegativeButton("Recusar", null)
                .show();
    }

    private String obterEmailLocalAtivo() {
        try {
            int idAtivo = sessaoManager != null ? sessaoManager.obterUtilizadorAtivo() : -1;
            if (idAtivo != -1) {
                Utilizador u = AppDatabase.getInstance(getApplicationContext()).utilizadorDao().obterPorId(idAtivo);
                if (u != null && u.email != null && u.email.contains("@") && !u.email.trim().endsWith("@membro")) {
                    return u.email.trim();
                }
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private void executarAceitacaoConvite(int idEquipaConvite, String nomeEquipaConvite) {
        DatabaseExecutor.getExecutor().execute(() -> {
            if (!temInternet()) {
                runOnUiThread(() -> Toast.makeText(
                        this,
                        "Sem internet. Liga a rede para aceitar o convite.",
                        Toast.LENGTH_SHORT
                ).show());
                return;
            }

            try {
                String tokenValido = sincronizadorSupabase.renovarOuObterTokenValido();

                String uuidUtilizador = "";
                String emailUtilizador = obterEmailLocalAtivo();

                if (tokenValido != null && !tokenValido.trim().isEmpty()) {
                    try {
                        uuidUtilizador = obterUuidUtilizadorAutenticado(tokenValido.trim());
                        String emailAuth = obterEmailUtilizadorAutenticado(tokenValido.trim());
                        if (emailAuth != null && !emailAuth.trim().isEmpty()) {
                            emailUtilizador = emailAuth.trim();
                        }
                    } catch (Exception eAuth) {
                        Log.w(TAG, "Token não validou em /auth/v1/user, a usar fallback local/email: " + eAuth.getMessage());
                    }
                }

                if ((uuidUtilizador == null || uuidUtilizador.isEmpty()) && emailUtilizador != null && !emailUtilizador.isEmpty()) {
                    try {
                        JSONArray rows = getSupabase(
                                "membro_equipa",
                                "select=id_utilizador,email&email=eq."
                                        + URLEncoder.encode(emailUtilizador, StandardCharsets.UTF_8.name())
                        );
                        for (int i = 0; i < rows.length(); i++) {
                            String uid = rows.getJSONObject(i).optString("id_utilizador", "").trim();
                            if (!uid.isEmpty()) {
                                uuidUtilizador = uid;
                                break;
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }

                if ((uuidUtilizador == null || uuidUtilizador.isEmpty())
                        && (emailUtilizador == null || emailUtilizador.isEmpty())) {
                    runOnUiThread(() -> Toast.makeText(
                            this,
                            "Não foi possível identificar a conta na Supabase.",
                            Toast.LENGTH_SHORT
                    ).show());
                    return;
                }

                int idEquipaRemotoAlvo = idEquipaConvite;
                String nomeEquipaFinal = nomeEquipaConvite;

                if (nomeEquipaConvite != null && !nomeEquipaConvite.trim().isEmpty()
                        && !nomeEquipaConvite.trim().startsWith("Equipa #")) {
                    JSONArray equipasPorNome = getSupabase(
                            "equipa",
                            "select=id_equipa,nome&nome=eq."
                                    + URLEncoder.encode(nomeEquipaConvite.trim(), StandardCharsets.UTF_8.name())
                    );
                    if (equipasPorNome.length() > 0) {
                        idEquipaRemotoAlvo = equipasPorNome.getJSONObject(0).optInt("id_equipa", idEquipaConvite);
                        nomeEquipaFinal = equipasPorNome.getJSONObject(0).optString("nome", nomeEquipaConvite).trim();
                    }
                } else {
                    JSONArray equipasPorId = getSupabase(
                            "equipa",
                            "select=id_equipa,nome&id_equipa=eq." + idEquipaConvite
                    );
                    if (equipasPorId.length() > 0) {
                        idEquipaRemotoAlvo = equipasPorId.getJSONObject(0).optInt("id_equipa", idEquipaConvite);
                        String nomeRem = equipasPorId.getJSONObject(0).optString("nome", "").trim();
                        if (!nomeRem.isEmpty()) {
                            nomeEquipaFinal = nomeRem;
                        }
                    }
                }

                JSONArray existentes = getSupabase(
                        "membro_equipa",
                        "select=id_equipa,id_utilizador,email&id_equipa=eq." + idEquipaRemotoAlvo
                );

                boolean jaExiste = false;
                for (int i = 0; i < existentes.length(); i++) {
                    JSONObject m = existentes.getJSONObject(i);
                    String uidM = m.optString("id_utilizador", "").trim();
                    String emM = m.optString("email", "").trim();
                    if ((uuidUtilizador != null && !uuidUtilizador.isEmpty() && uuidUtilizador.equalsIgnoreCase(uidM))
                            || (emailUtilizador != null && !emailUtilizador.isEmpty() && emailUtilizador.equalsIgnoreCase(emM))) {
                        jaExiste = true;
                        break;
                    }
                }

                if (!jaExiste && (uuidUtilizador == null || uuidUtilizador.isEmpty())) {
                    // id_utilizador é NOT NULL em membro_equipa
                    uuidUtilizador = sincronizadorSupabase.obterUuidUtilizadorGuardado(emailUtilizador);
                    if (uuidUtilizador == null || uuidUtilizador.isEmpty()) {
                        throw new Exception("Sem sessão Supabase válida. Inicia sessão online e tenta novamente.");
                    }
                }

                if (!jaExiste) {
                    JSONObject membro = new JSONObject();
                    membro.put("id_equipa", idEquipaRemotoAlvo);
                    if (uuidUtilizador != null && !uuidUtilizador.isEmpty()) {
                        membro.put("id_utilizador", uuidUtilizador);
                    }
                    if (emailUtilizador != null && !emailUtilizador.isEmpty()) {
                        membro.put("email", emailUtilizador);
                    }
                    try {
                        postSupabase("membro_equipa", membro);
                    } catch (Exception postEx) {
                        String msg = postEx.getMessage() != null ? postEx.getMessage() : "";
                        if (!msg.contains("HTTP 409")) {
                            throw postEx;
                        }
                    }
                } else if (emailUtilizador != null && !emailUtilizador.isEmpty()) {
                    try {
                        String filtro = (uuidUtilizador != null && !uuidUtilizador.isEmpty())
                                ? "id_equipa=eq." + idEquipaRemotoAlvo + "&id_utilizador=eq."
                                  + URLEncoder.encode(uuidUtilizador, StandardCharsets.UTF_8.name())
                                : "id_equipa=eq." + idEquipaRemotoAlvo + "&email=eq."
                                  + URLEncoder.encode(emailUtilizador, StandardCharsets.UTF_8.name());
                        JSONObject patchBody = new JSONObject();
                        patchBody.put("email", emailUtilizador);
                        patchSupabase("membro_equipa", filtro, patchBody);
                    } catch (Exception ignored) {
                    }
                }

                final int idEquipaFinalRemoto = idEquipaRemotoAlvo;
                final String nomeParaAbrir = nomeEquipaFinal;

                equipaRepository.obterTodas(todasLocais -> {
                    int idLocalAlvo = -1;
                    if (todasLocais != null) {
                        for (Equipa e : todasLocais) {
                            if (e.idEquipa == idEquipaFinalRemoto || nomeParaAbrir.equalsIgnoreCase(e.nome)) {
                                idLocalAlvo = e.idEquipa;
                                break;
                            }
                        }
                    }
                    if (idLocalAlvo <= 0) {
                        long novoId = equipaRepository.inserirSync(new Equipa(nomeParaAbrir));
                        idLocalAlvo = (int) novoId;
                    }
                    if (idUtilizador != -1 && idLocalAlvo > 0) {
                        equipaRepository.adicionarMembro(idUtilizador, idLocalAlvo, null);
                    }
                    final int idAbrir = idLocalAlvo > 0 ? idLocalAlvo : idEquipaFinalRemoto;

                    sincronizadorSupabase.sincronizarTudo((ok, det) -> runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        Toast.makeText(
                                this,
                                "Entraste na equipa \"" + nomeParaAbrir + "\"!",
                                Toast.LENGTH_SHORT
                        ).show();
                        carregarEquipas();
                        Intent abreProjetos = new Intent(this, ListaProjetosActivity.class);
                        abreProjetos.putExtra(EXTRA_ID_EQUIPA, idAbrir);
                        abreProjetos.putExtra(EXTRA_NOME_EQUIPA, nomeParaAbrir);
                        startActivity(abreProjetos);
                    }));
                });
            } catch (Exception e) {
                String detalhe = e.getMessage() != null ? e.getMessage() : "Erro desconhecido";
                Log.e(TAG, "Falha ao aceitar convite: " + detalhe, e);
                runOnUiThread(() -> Toast.makeText(
                        this,
                        "Erro ao aceitar convite: " + detalhe,
                        Toast.LENGTH_LONG
                ).show());
            }
        });
    }

    private String obterUuidUtilizadorAutenticado(String bearerToken) throws Exception {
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
        JSONObject userJson = new JSONObject(corpo);
        return userJson.optString("id", "");
    }

    private String obterEmailUtilizadorAutenticado(String bearerToken) {
        try {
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

            if (code >= 200 && code < 300) {
                return new JSONObject(corpo).optString("email", "").trim();
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private void confirmarLogout() {
        new AlertDialog.Builder(this)
                .setTitle("Terminar sessão")
                .setMessage("Tens a certeza que queres sair da tua conta?")
                .setPositiveButton("Sair", (dialog, which) -> {
                    supabaseAuth.logout();
                    sessaoManager.terminarSessao();
                    Intent intent = new Intent(this, LoginActivity.class);
                    intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    startActivity(intent);
                    finish();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void carregarEquipas() {
        EquipaRepository.OnListaEquipasCallback callback =
                lista -> runOnUiThread(() -> mostrarEquipas(lista));

        if (idUtilizador != -1) {
            equipaRepository.obterPorUtilizador(idUtilizador, callback);
        } else {
            equipaRepository.obterTodas(callback);
        }
    }

    private void mostrarEquipas(List<Equipa> lista) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        adapter.setEquipas(lista);
        binding.tvVazio.setVisibility(
                lista == null || lista.isEmpty() ? View.VISIBLE : View.GONE
        );
    }

    private void mostrarDialogoNovaEquipa() {
        EditText input = criarCampoNome("");

        new AlertDialog.Builder(this)
                .setTitle("Nova equipa")
                .setView(envolver(input))
                .setPositiveButton("Criar", (dialog, which) -> {
                    String nome = input.getText().toString().trim();
                    if (nome.isEmpty()) {
                        Toast.makeText(this, "O nome não pode estar vazio.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    criarEquipa(nome);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void criarEquipa(String nome) {
        equipaRepository.inserir(new Equipa(nome), id -> {
            if (idUtilizador != -1 && id > 0) {
                equipaRepository.adicionarMembro(idUtilizador, (int) id, r -> {
                    carregarEquipas();
                    enviarEquipaSupabase(nome);
                });
            } else {
                carregarEquipas();
                enviarEquipaSupabase(nome);
            }
        });
    }

    private void mostrarDialogoEditarEquipa(Equipa equipa) {
        final String nomeAnterior = equipa.nome != null ? equipa.nome.trim() : "";
        EditText input = criarCampoNome(nomeAnterior);

        new AlertDialog.Builder(this)
                .setTitle("Editar nome")
                .setView(envolver(input))
                .setPositiveButton("Guardar", (dialog, which) -> {
                    String nome = input.getText().toString().trim();
                    if (nome.isEmpty()) {
                        Toast.makeText(this, "O nome não pode estar vazio.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    equipaRepository.atualizarNome(equipa.idEquipa, nome, r -> {
                        carregarEquipas();
                        editarEquipaSupabase(nomeAnterior, nome);
                    });
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void confirmarEliminarEquipa(Equipa equipa) {
        final String nomeEquipa = equipa.nome != null ? equipa.nome.trim() : "";
        new AlertDialog.Builder(this)
                .setTitle("Eliminar equipa")
                .setMessage("Queres eliminar \"" + equipa.nome + "\"? " +
                        "Os projetos desta equipa também serão eliminados.")
                .setPositiveButton("Eliminar", (dialog, which) ->
                        equipaRepository.eliminar(equipa, r -> {
                            carregarEquipas();
                            eliminarEquipaSupabase(nomeEquipa);
                        }))
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void enviarEquipaSupabase(String nomeEquipa) {
        DatabaseExecutor.getExecutor().execute(() -> {
            if (!temInternet()) {
                filaPendentes.adicionarEquipaPendente(nomeEquipa);
                return;
            }
            try {
                enviarEquipaDiretoSupabase(nomeEquipa);
                registarCriadorEmMembroEquipaSePossivel(nomeEquipa);
            } catch (Exception e) {
                Log.e(TAG, "Falha ao enviar equipa para Supabase: " + e.getMessage(), e);
                filaPendentes.adicionarEquipaPendente(nomeEquipa);
            }
        });
    }

    private void registarCriadorEmMembroEquipaSePossivel(String nomeEquipa) {
        try {
            sincronizadorSupabase.garantirMembroAtualNaEquipa(nomeEquipa);
        } catch (Exception e) {
            // Já não é engolido em silêncio: sem membro_equipa a equipa deixa de aparecer após o pull.
            Log.w(TAG, "Não foi possível registar o criador em membro_equipa: " + e.getMessage());
            filaPendentes.adicionarEquipaPendente(nomeEquipa);
        }
    }

    private void editarEquipaSupabase(String nomeAntigo, String novoNome) {
        DatabaseExecutor.getExecutor().execute(() -> {
            if (!temInternet()) {
                filaPendentes.adicionarEditarEquipaPendente(nomeAntigo, novoNome);
                return;
            }
            try {
                editarEquipaDiretoSupabase(nomeAntigo, novoNome);
            } catch (Exception e) {
                Log.e(TAG, "Falha ao editar equipa na Supabase: " + e.getMessage(), e);
                filaPendentes.adicionarEditarEquipaPendente(nomeAntigo, novoNome);
            }
        });
    }

    private void eliminarEquipaSupabase(String nomeEquipa) {
        DatabaseExecutor.getExecutor().execute(() -> {
            if (!temInternet()) {
                filaPendentes.adicionarEliminarEquipaPendente(nomeEquipa);
                return;
            }
            try {
                eliminarEquipaDiretoSupabase(nomeEquipa);
            } catch (Exception e) {
                Log.e(TAG, "Falha ao eliminar equipa na Supabase: " + e.getMessage(), e);
                filaPendentes.adicionarEliminarEquipaPendente(nomeEquipa);
            }
        });
    }

    private void enviarEquipaDiretoSupabase(String nomeEquipa) throws Exception {
        sincronizadorSupabase.enviarEquipaDiretoSupabase(nomeEquipa);
    }

    private void editarEquipaDiretoSupabase(String nomeAntigo, String novoNome) throws Exception {
        sincronizadorSupabase.editarEquipaDiretoSupabase(nomeAntigo, novoNome);
    }

    private void eliminarEquipaDiretoSupabase(String nomeEquipa) throws Exception {
        sincronizadorSupabase.eliminarEquipaDiretoSupabase(nomeEquipa);
    }

    private void sincronizarEquipasComSupabase() {
        DatabaseExecutor.getExecutor().execute(() -> {
            if (!temInternet()) {
                return;
            }
            try {
                filaPendentes.processarPendentes(sincronizadorSupabase.criarOperacaoSender());
                carregarEquipas();
            } catch (Exception e) {
                Log.e(TAG, "Falha ao sincronizar equipas com Supabase: " + e.getMessage(), e);
            }
        });
    }

    private boolean temInternet() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) {
            return false;
        }
        Network net = cm.getActiveNetwork();
        if (net == null) {
            return false;
        }
        NetworkCapabilities caps = cm.getNetworkCapabilities(net);
        return caps != null && (
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        );
    }

    private String obterTokenAuth() {
        return SUPABASE_ANON_KEY;
    }

    private void postSupabase(String tabela, JSONObject payload) throws Exception {
        postSupabaseComToken(tabela, payload, obterTokenAuth());
    }

    private void postSupabaseComToken(String tabela, JSONObject payload, String bearerToken) throws Exception {
        URL url = new URL(SUPABASE_URL + "/rest/v1/" + tabela);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        conn.setRequestMethod("POST");
        conn.setRequestProperty("apikey", SUPABASE_ANON_KEY);
        conn.setRequestProperty("Authorization", "Bearer " + bearerToken);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("Prefer", "return=minimal");
        conn.setDoOutput(true);

        try (OutputStream os = conn.getOutputStream()) {
            os.write(payload.toString().getBytes(StandardCharsets.UTF_8));
        }

        int code = conn.getResponseCode();
        String corpo = lerResposta(conn, code);
        conn.disconnect();
        if (code < 200 || code >= 300) {
            throw new Exception("HTTP " + code + " (POST " + tabela + "): " + corpo);
        }
    }

    private void patchSupabase(String tabela, String query, JSONObject payload) throws Exception {
        patchSupabaseComToken(tabela, query, payload, obterTokenAuth());
    }

    private void patchSupabaseComToken(String tabela, String query, JSONObject payload, String bearerToken) throws Exception {
        String endpoint = SUPABASE_URL + "/rest/v1/" + tabela
                + (query != null && !query.isEmpty() ? "?" + query : "");
        URL url = new URL(endpoint);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        conn.setRequestMethod("PATCH");
        conn.setRequestProperty("apikey", SUPABASE_ANON_KEY);
        conn.setRequestProperty("Authorization", "Bearer " + bearerToken);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("Prefer", "return=minimal");
        conn.setDoOutput(true);

        try (OutputStream os = conn.getOutputStream()) {
            os.write(payload.toString().getBytes(StandardCharsets.UTF_8));
        }

        int code = conn.getResponseCode();
        String corpo = lerResposta(conn, code);
        conn.disconnect();
        if (code < 200 || code >= 300) {
            throw new Exception("HTTP " + code + " (PATCH " + tabela + "): " + corpo);
        }
    }

    private void deleteSupabase(String tabela, String query) throws Exception {
        String endpoint = SUPABASE_URL + "/rest/v1/" + tabela
                + (query != null && !query.isEmpty() ? "?" + query : "");
        URL url = new URL(endpoint);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        conn.setRequestMethod("DELETE");
        conn.setRequestProperty("apikey", SUPABASE_ANON_KEY);
        conn.setRequestProperty("Authorization", "Bearer " + obterTokenAuth());
        conn.setRequestProperty("Prefer", "return=minimal");

        int code = conn.getResponseCode();
        String corpo = lerResposta(conn, code);
        conn.disconnect();
        if (code < 200 || code >= 300) {
            throw new Exception("HTTP " + code + " (DELETE " + tabela + "): " + corpo);
        }
    }

    private JSONArray getSupabase(String tabela, String query) throws Exception {
        return getSupabaseComToken(tabela, query, obterTokenAuth());
    }

    private JSONArray getSupabaseComToken(String tabela, String query, String bearerToken) throws Exception {
        String endpoint = SUPABASE_URL + "/rest/v1/" + tabela
                + (query != null && !query.isEmpty() ? "?" + query : "");
        URL url = new URL(endpoint);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        conn.setRequestMethod("GET");
        conn.setRequestProperty("apikey", SUPABASE_ANON_KEY);
        conn.setRequestProperty("Authorization", "Bearer " + bearerToken);
        conn.setRequestProperty("Accept", "application/json");

        int code = conn.getResponseCode();
        String corpo = lerResposta(conn, code);
        conn.disconnect();
        if (code < 200 || code >= 300) {
            throw new Exception("HTTP " + code + " (GET " + tabela + "): " + corpo);
        }
        return new JSONArray(corpo);
    }

    private String lerResposta(HttpURLConnection conn, int code) throws IOException {
        InputStream is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
        if (is == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String linha;
            while ((linha = br.readLine()) != null) {
                sb.append(linha);
            }
        }
        return sb.toString();
    }

    private EditText criarCampoNome(String textoInicial) {
        EditText input = new EditText(this);
        input.setHint("Nome da equipa");
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setText(textoInicial);
        input.setSelection(input.getText().length());
        return input;
    }

    private FrameLayout envolver(View view) {
        int margem = (int) (24 * getResources().getDisplayMetrics().density);
        FrameLayout container = new FrameLayout(this);
        container.setPadding(margem, margem / 2, margem, 0);
        container.addView(view);
        return container;
    }
}