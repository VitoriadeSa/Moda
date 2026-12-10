package pt.ubi.di.pdm.modadebolsa;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.text.InputType;
import android.util.Log;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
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
import pt.ubi.di.pdm.modadebolsa.data.Projeto;
import pt.ubi.di.pdm.modadebolsa.data.Utilizador;
import pt.ubi.di.pdm.modadebolsa.data.repository.DatabaseExecutor;
import pt.ubi.di.pdm.modadebolsa.data.repository.EquipaRepository;
import pt.ubi.di.pdm.modadebolsa.data.repository.ProjetoRepository;
import pt.ubi.di.pdm.modadebolsa.data.repository.RepositoryProvider;
import pt.ubi.di.pdm.modadebolsa.data.repository.UtilizadorRepository;
import pt.ubi.di.pdm.modadebolsa.databinding.ActivityListaProjetosBinding;
import pt.ubi.di.pdm.modadebolsa.ui.Dialogos;
import pt.ubi.di.pdm.modadebolsa.ui.ListaAdapter;
import pt.ubi.di.pdm.modadebolsa.ui.NavegacaoInferior;
import pt.ubi.di.pdm.modadebolsa.ui.ProjetoAdapter;

public class ListaProjetosActivity extends AppCompatActivity {

    private static final String TAG = "ModaConvite";

    private static final String SUPABASE_URL = "https://vjqvzvoijendzefjpfbp.supabase.co";
    private static final String SUPABASE_ANON_KEY = "sb_publishable_TTBDalIlfgb0pzXIq5Bnrw_eXrnQgM6";

    public static final String EXTRA_ID_PROJETO = "idProjeto";
    public static final String EXTRA_NOME_EQUIPA = "nomeEquipa";
    private static final String EXTRA_NOME_PROJETO = "nomeProjeto";

    private @NonNull ActivityListaProjetosBinding binding;

    private ProjetoRepository projetoRepository;
    private ProjetoAdapter adapter;
    private EquipaRepository equipaRepository;
    private UtilizadorRepository utilizadorRepository;
    private SessaoManager sessaoManager;
    private SupabaseAuth supabaseAuth;
    private FilaPendentes filaPendentes;
    private SincronizadorSupabase sincronizadorSupabase;

    private final ListaAdapter<Utilizador> adapterMembros =
            new ListaAdapter<>(R.layout.item_membro, this::ligarMembro);
    private int idEquipa;
    private String nomeEquipa;
    private int idUtilizadorAtivo;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityListaProjetosBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        idEquipa = getIntent().getIntExtra(
                ColaboracaoActivity.EXTRA_ID_EQUIPA,
                -1
        );

        nomeEquipa = getIntent().getStringExtra(ColaboracaoActivity.EXTRA_NOME_EQUIPA);
        binding.tvTitulo.setText(nomeEquipa != null ? "Projetos de " + nomeEquipa : "Projetos");

        if (idEquipa == -1) {
            Toast.makeText(this, "Não foi possível identificar a equipa.",
                    Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        sessaoManager = new SessaoManager(this);
        supabaseAuth = new SupabaseAuth(this);
        filaPendentes = new FilaPendentes(this);
        sincronizadorSupabase = new SincronizadorSupabase(this);
        idUtilizadorAtivo = sessaoManager.obterUtilizadorAtivo();

        NavegacaoInferior.configurar(this, binding.bottomNav, R.id.nav_colaboracao);
        binding.ivLogoTop.setOnClickListener(v -> NavegacaoInferior.irParaInicio(this));
        binding.btnVoltar.setOnClickListener(v -> finish());

        projetoRepository = new RepositoryProvider(this).getProjetoRepository();
        AppDatabase db = AppDatabase.getInstance(this);
        equipaRepository = new EquipaRepository(db.equipaDao());
        utilizadorRepository = new UtilizadorRepository(db.utilizadorDao());

        adapter = new ProjetoAdapter(
                projeto -> {
                    Intent i = new Intent(this, ProjetoActivity.class);
                    i.putExtra(EXTRA_ID_PROJETO, projeto.idProjeto);
                    i.putExtra(EXTRA_NOME_PROJETO, projeto.nome);
                    startActivity(i);

                    overridePendingTransition(
                            R.anim.slide_in_right,
                            R.anim.slide_out_left
                    );
                },
                new ProjetoAdapter.OnProjetoMenuListener() {
                    @Override
                    public void onEditar(Projeto projeto) {
                        mostrarDialogoEditarProjeto(projeto);
                    }

                    @Override
                    public void onEliminar(Projeto projeto) {
                        confirmarEliminarProjeto(projeto);
                    }
                }
        );

        binding.rvMembros.setAdapter(adapterMembros);
        binding.btnAdicionarMembro.setOnClickListener(v -> adicionarMembro());

        binding.rvProjetos.setAdapter(adapter);

        binding.fabNovoProjeto.setOnClickListener(
                v -> mostrarDialogoNovoProjeto()
        );
    }

    @Override
    protected void onResume() {
        super.onResume();
        idUtilizadorAtivo = sessaoManager.obterUtilizadorAtivo();
        carregarProjetos();
        carregarMembros();
        sincronizarProjetosComSupabase();

        sincronizadorSupabase.sincronizarTudo((sucesso, detalhe) -> {
            if (sucesso && !isFinishing()) {
                runOnUiThread(() -> {
                    carregarProjetos();
                    carregarMembros();
                });
            }
        });
    }

    private void carregarProjetos() {
        ProjetoRepository.OnListaProjetosCallback callback =
                lista -> runOnUiThread(() -> mostrarProjetos(lista));
        projetoRepository.obterPorEquipa(idEquipa, callback);
    }

    private void mostrarProjetos(List<Projeto> lista) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        adapter.setProjetos(lista);
        binding.tvVazio.setVisibility(
                lista == null || lista.isEmpty() ? View.VISIBLE : View.GONE
        );
    }

    private void carregarMembros() {
        equipaRepository.obterMembros(idEquipa,
                m -> naUi(() -> adapterMembros.setLista(m)));
    }

    private void adicionarMembro() {
        String nomeLimpo = (nomeEquipa != null && !nomeEquipa.trim().isEmpty())
                ? nomeEquipa.trim()
                : "Equipa";
        String nomeEncoded;
        try {
            nomeEncoded = URLEncoder.encode(nomeLimpo, StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            nomeEncoded = nomeLimpo;
        }

        final String linkConvite = "modadebolsa://convite?equipa=" + idEquipa + "&nome=" + nomeEncoded;
        final String mensagemPartilha = "Entra na equipa \"" + nomeLimpo + "\" no Moda de Bolsa:\n" + linkConvite;

        new AlertDialog.Builder(this)
                .setTitle("Convidar por link")
                .setMessage("Partilha este link com quem queres adicionar à equipa:\n\n" + linkConvite)
                .setPositiveButton("Partilhar", (dialog, which) -> {
                    Intent sendIntent = new Intent(Intent.ACTION_SEND);
                    sendIntent.setType("text/plain");
                    sendIntent.putExtra(Intent.EXTRA_TEXT, mensagemPartilha);
                    startActivity(Intent.createChooser(sendIntent, "Partilhar convite da equipa"));
                })
                .setNeutralButton("Copiar link", (dialog, which) -> {
                    ClipboardManager clipboard =
                            (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (clipboard != null) {
                        ClipData clip = ClipData.newPlainText("Link de convite", linkConvite);
                        clipboard.setPrimaryClip(clip);
                        toast("Link de convite copiado!");
                    }
                })
                .setNegativeButton("Fechar", null)
                .show();
    }

    private void ligarMembro(View v, Utilizador u) {
        ((TextView) v.findViewById(R.id.tvEmailMembro)).setText(u.email);

        v.setOnLongClickListener(x -> {
            Dialogos.confirmar(this, "Remover membro",
                    "Remover " + u.email + " da equipa? Perde o acesso a todos os projetos da equipa.",
                    "Remover",
                    () -> equipaRepository.removerMembro(u.idUtilizador, idEquipa, r -> carregarMembros()));
            return true;
        });
    }

    private void naUi(Runnable acao) {
        if (!isFinishing() && !isDestroyed()) {
            runOnUiThread(acao);
        }
    }

    private void mostrarDialogoNovoProjeto() {
        EditText input = criarCampoNome("");

        new AlertDialog.Builder(this)
                .setTitle("Novo projeto")
                .setView(envolver(input))
                .setPositiveButton("Criar", (dialog, which) -> {
                    String nome = input.getText().toString().trim();
                    if (nome.isEmpty()) {
                        Toast.makeText(this, "O nome não pode estar vazio.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    criarProjeto(nome);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void criarProjeto(String nome) {
        projetoRepository.inserir(new Projeto(idEquipa, nome), id -> {
            carregarProjetos();
            enviarProjetoSupabase(nome);
        });
    }

    private void enviarProjetoSupabase(String nomeProjeto) {
        DatabaseExecutor.getExecutor().execute(() -> {
            if (!temInternet()) {
                filaPendentes.adicionarProjetoPendente(idEquipa, nomeProjeto);
                return;
            }
            try {
                enviarProjetoDiretoSupabase(idEquipa, nomeProjeto);
            } catch (Exception e) {
                Log.e(TAG, "Falha ao enviar projeto para Supabase: " + e.getMessage(), e);
                filaPendentes.adicionarProjetoPendente(idEquipa, nomeProjeto);
            }
        });
    }

    private void editarProjetoSupabase(String nomeAntigo, String novoNome) {
        DatabaseExecutor.getExecutor().execute(() -> {
            if (!temInternet()) {
                filaPendentes.adicionarEditarProjetoPendente(idEquipa, nomeAntigo, novoNome);
                return;
            }
            try {
                editarProjetoDiretoSupabase(idEquipa, nomeAntigo, novoNome);
            } catch (Exception e) {
                Log.e(TAG, "Falha ao editar projeto na Supabase: " + e.getMessage(), e);
                filaPendentes.adicionarEditarProjetoPendente(idEquipa, nomeAntigo, novoNome);
            }
        });
    }

    private void eliminarProjetoSupabase(String nomeProjeto) {
        DatabaseExecutor.getExecutor().execute(() -> {
            if (!temInternet()) {
                filaPendentes.adicionarEliminarProjetoPendente(idEquipa, nomeProjeto);
                return;
            }
            try {
                eliminarProjetoDiretoSupabase(idEquipa, nomeProjeto);
            } catch (Exception e) {
                Log.e(TAG, "Falha ao eliminar projeto na Supabase: " + e.getMessage(), e);
                filaPendentes.adicionarEliminarProjetoPendente(idEquipa, nomeProjeto);
            }
        });
    }

    private void enviarEquipaDiretoSupabase(String nomeEquipa) throws Exception {
        JSONObject json = new JSONObject();
        json.put("nome", nomeEquipa);
        postSupabase("equipa", json);
    }

    private void editarEquipaDiretoSupabase(String nomeAntigo, String novoNome) throws Exception {
        String filtroNome = !nomeAntigo.isEmpty() ? nomeAntigo : novoNome;
        String query = "nome=eq." + URLEncoder.encode(filtroNome, StandardCharsets.UTF_8.name());
        JSONObject body = new JSONObject();
        body.put("nome", novoNome);
        patchSupabase("equipa", query, body);
    }

    private void eliminarEquipaDiretoSupabase(String nomeEquipa) throws Exception {
        String query = "nome=eq." + URLEncoder.encode(nomeEquipa, StandardCharsets.UTF_8.name());
        deleteSupabase("equipa", query);
    }

    private void enviarProjetoDiretoSupabase(int alvoEquipa, String nomeProjeto) throws Exception {
        JSONObject json = new JSONObject();
        json.put("nome", nomeProjeto);
        json.put("id_equipa", alvoEquipa);
        postSupabase("projeto", json);
    }

    private void editarProjetoDiretoSupabase(int alvoEquipa, String nomeAntigo, String novoNome) throws Exception {
        String filtroNome = !nomeAntigo.isEmpty() ? nomeAntigo : novoNome;
        String query = "id_equipa=eq." + alvoEquipa
                + "&nome=eq." + URLEncoder.encode(filtroNome, StandardCharsets.UTF_8.name());
        JSONObject body = new JSONObject();
        body.put("nome", novoNome);
        patchSupabase("projeto", query, body);
    }

    private void eliminarProjetoDiretoSupabase(int alvoEquipa, String nomeProjeto) throws Exception {
        String query = "id_equipa=eq." + alvoEquipa
                + "&nome=eq." + URLEncoder.encode(nomeProjeto, StandardCharsets.UTF_8.name());
        deleteSupabase("projeto", query);
    }

    private void sincronizarProjetosComSupabase() {
        DatabaseExecutor.getExecutor().execute(() -> {
            if (!temInternet()) {
                return;
            }
            try {
                filaPendentes.processarPendentes(new FilaPendentes.OperacaoSender() {
                    @Override
                    public void enviarEquipa(String nome) throws Exception {
                        enviarEquipaDiretoSupabase(nome);
                    }

                    @Override
                    public void editarEquipa(String nomeAntigo, String novoNome) throws Exception {
                        editarEquipaDiretoSupabase(nomeAntigo, novoNome);
                    }

                    @Override
                    public void eliminarEquipa(String nome) throws Exception {
                        eliminarEquipaDiretoSupabase(nome);
                    }

                    @Override
                    public void enviarProjeto(int alvoEquipa, String nome) throws Exception {
                        enviarProjetoDiretoSupabase(alvoEquipa, nome);
                    }

                    @Override
                    public void editarProjeto(int alvoEquipa, String nomeAntigo, String novoNome) throws Exception {
                        editarProjetoDiretoSupabase(alvoEquipa, nomeAntigo, novoNome);
                    }

                    @Override
                    public void eliminarProjeto(int alvoEquipa, String nome) throws Exception {
                        eliminarProjetoDiretoSupabase(alvoEquipa, nome);
                    }

                    @Override
                    public void enviarItem(int idProjeto, String conteudo, boolean concluido) throws Exception {
                        sincronizadorSupabase.enviarItemDiretoSupabase(idProjeto, conteudo, concluido);
                    }

                    @Override
                    public void editarItem(int idProjeto, String conteudoAntigo, String novoConteudo) throws Exception {
                        sincronizadorSupabase.editarItemDiretoSupabase(idProjeto, conteudoAntigo, novoConteudo);
                    }

                    @Override
                    public void atualizarConcluidoItem(int idProjeto, String conteudo, boolean concluido) throws Exception {
                        sincronizadorSupabase.atualizarConcluidoItemDiretoSupabase(idProjeto, conteudo, concluido);
                    }

                    @Override
                    public void eliminarItem(int idProjeto, String conteudo) throws Exception {
                        sincronizadorSupabase.eliminarItemDiretoSupabase(idProjeto, conteudo);
                    }

                    @Override
                    public void alterarAssociacao(
                            boolean adicionar,
                            int idProjeto,
                            String tabelaAssociacao,
                            String colunaFilho,
                            String chaveLocal
                    ) throws Exception {
                        sincronizadorSupabase.alterarAssociacaoDiretoSupabase(
                                adicionar, idProjeto, tabelaAssociacao, colunaFilho, chaveLocal
                        );
                    }
                });

                JSONArray remotos = getSupabase(
                        "projeto",
                        "select=id_projeto,id_equipa,nome&id_equipa=eq." + idEquipa
                );
                projetoRepository.obterPorEquipa(idEquipa, locais -> {
                    for (int i = 0; i < remotos.length(); i++) {
                        try {
                            JSONObject obj = remotos.getJSONObject(i);
                            String nomeRemoto = obj.optString("nome", "").trim();
                            if (nomeRemoto.isEmpty()) {
                                continue;
                            }

                            boolean existe = false;
                            if (locais != null) {
                                for (Projeto p : locais) {
                                    if (nomeRemoto.equalsIgnoreCase(p.nome)) {
                                        existe = true;
                                        break;
                                    }
                                }
                            }
                            if (!existe) {
                                projetoRepository.inserir(new Projeto(idEquipa, nomeRemoto), null);
                            }
                        } catch (Exception ignored) {
                        }
                    }
                    carregarProjetos();
                });
            } catch (Exception e) {
                Log.e(TAG, "Falha ao sincronizar projetos com Supabase: " + e.getMessage(), e);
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
        if (supabaseAuth != null && supabaseAuth.getAccessToken() != null
                && !supabaseAuth.getAccessToken().isEmpty()) {
            return supabaseAuth.getAccessToken();
        }
        if (sessaoManager != null && sessaoManager.obterAccessToken() != null
                && !sessaoManager.obterAccessToken().isEmpty()) {
            return sessaoManager.obterAccessToken();
        }
        return SUPABASE_ANON_KEY;
    }

    private void postSupabase(String tabela, JSONObject payload) throws Exception {
        URL url = new URL(SUPABASE_URL + "/rest/v1/" + tabela);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        conn.setRequestMethod("POST");
        conn.setRequestProperty("apikey", SUPABASE_ANON_KEY);
        conn.setRequestProperty("Authorization", "Bearer " + obterTokenAuth());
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
        String endpoint = SUPABASE_URL + "/rest/v1/" + tabela
                + (query != null && !query.isEmpty() ? "?" + query : "");
        URL url = new URL(endpoint);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        conn.setRequestMethod("PATCH");
        conn.setRequestProperty("apikey", SUPABASE_ANON_KEY);
        conn.setRequestProperty("Authorization", "Bearer " + obterTokenAuth());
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
        String endpoint = SUPABASE_URL + "/rest/v1/" + tabela
                + (query != null && !query.isEmpty() ? "?" + query : "");
        URL url = new URL(endpoint);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        conn.setRequestMethod("GET");
        conn.setRequestProperty("apikey", SUPABASE_ANON_KEY);
        conn.setRequestProperty("Authorization", "Bearer " + obterTokenAuth());
        conn.setRequestProperty("Accept", "application/json");

        int code = conn.getResponseCode();
        InputStream is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (is != null) {
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String linha;
                while ((linha = br.readLine()) != null) {
                    sb.append(linha);
                }
            }
        }
        conn.disconnect();
        if (code < 200 || code >= 300) {
            throw new Exception("HTTP " + code + " (GET " + tabela + "): " + corpoOuVazio(sb));
        }
        return new JSONArray(sb.toString());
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

    private String corpoOuVazio(StringBuilder sb) {
        return sb != null ? sb.toString() : "";
    }

    private void mostrarDialogoEditarProjeto(Projeto projeto) {
        final String nomeAnterior = projeto.nome != null ? projeto.nome.trim() : "";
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
                    projetoRepository.atualizarNome(projeto.idProjeto, nome, r -> {
                        carregarProjetos();
                        editarProjetoSupabase(nomeAnterior, nome);
                    });
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void confirmarEliminarProjeto(Projeto projeto) {
        final String nomeProjeto = projeto.nome != null ? projeto.nome.trim() : "";
        new AlertDialog.Builder(this)
                .setTitle("Eliminar projeto")
                .setMessage("Queres eliminar \"" + projeto.nome + "\"? " +
                        "O progresso deste projeto também será eliminado.")
                .setPositiveButton("Eliminar", (dialog, which) ->
                        projetoRepository.eliminar(projeto, r -> {
                            carregarProjetos();
                            eliminarProjetoSupabase(nomeProjeto);
                        }))
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private EditText criarCampoNome(String textoInicial) {
        EditText input = new EditText(this);
        input.setHint("Nome do projeto");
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

    private void toast(String texto) {
        Toast.makeText(this, texto, Toast.LENGTH_SHORT).show();
    }
}