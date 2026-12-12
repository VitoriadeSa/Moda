package pt.ubi.di.pdm.modadebolsa;

import android.app.DatePickerDialog;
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
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import pt.ubi.di.pdm.modadebolsa.data.AppDatabase;
import pt.ubi.di.pdm.modadebolsa.data.Cor;
import pt.ubi.di.pdm.modadebolsa.data.Item;
import pt.ubi.di.pdm.modadebolsa.data.Molde;
import pt.ubi.di.pdm.modadebolsa.data.Projeto;
import pt.ubi.di.pdm.modadebolsa.data.Tecido;
import pt.ubi.di.pdm.modadebolsa.data.repository.DatabaseExecutor;
import pt.ubi.di.pdm.modadebolsa.data.repository.ItemRepository;
import pt.ubi.di.pdm.modadebolsa.data.repository.ProjetoRepository;
import pt.ubi.di.pdm.modadebolsa.databinding.ActivityProjetoBinding;
import pt.ubi.di.pdm.modadebolsa.notifications.LembreteScheduler;
import pt.ubi.di.pdm.modadebolsa.notifications.NotificacaoHelper;
import pt.ubi.di.pdm.modadebolsa.notifications.PermissaoNotificacoes;
import pt.ubi.di.pdm.modadebolsa.ui.CorUtil;
import pt.ubi.di.pdm.modadebolsa.ui.Dialogos;
import pt.ubi.di.pdm.modadebolsa.ui.ItemProjetoAdapter;
import pt.ubi.di.pdm.modadebolsa.ui.ListaAdapter;
import pt.ubi.di.pdm.modadebolsa.ui.NavegacaoInferior;
import pt.ubi.di.pdm.modadebolsa.ui.Silhuetas;

public class ProjetoActivity extends AppCompatActivity {

    private static final String TAG = "ProjetoActivitySync";
    private static final long INTERVALO_SYNC_MS = 4000L;

    public static final String EXTRA_ID_PROJETO = "idProjeto";
    public static final String EXTRA_NOME_PROJETO = "nomeProjeto";

    private static final String SUPABASE_URL = "https://vjqvzvoijendzefjpfbp.supabase.co";
    private static final String SUPABASE_ANON_KEY = "sb_publishable_TTBDalIlfgb0pzXIq5Bnrw_eXrnQgM6";

    private static final int TEXTO =
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;

    private @NonNull ActivityProjetoBinding binding;
    private int idProjeto;
    private int idUtilizadorAtivo;
    private volatile Projeto projeto;
    private volatile String nomeAnteriorRemoto = "";

    private AppDatabase db;
    private ProjetoRepository projetoRepository;
    private ItemRepository itemRepository;
    private SessaoManager sessaoManager;
    private SincronizadorSupabase sincronizadorSupabase;
    private FilaPendentes filaPendentes;
    private PermissaoNotificacoes permissaoNotificacoes;

    private final Handler syncHandler = new Handler(Looper.getMainLooper());
    private boolean syncAtivo = false;

    private final Runnable syncRunnable = new Runnable() {
        @Override
        public void run() {
            if (!syncAtivo || isFinishing() || isDestroyed()) {
                return;
            }
            executarCicloSincronizacao();
            syncHandler.postDelayed(this, INTERVALO_SYNC_MS);
        }
    };

    private final ListaAdapter<Item> adapterPorFazer =
            new ListaAdapter<>(R.layout.item_tarefa, this::ligarTarefa);
    private final ListaAdapter<Item> adapterFeito =
            new ListaAdapter<>(R.layout.item_tarefa, this::ligarTarefa);
    private final ListaAdapter<Cor> adapterCores =
            new ListaAdapter<>(R.layout.layout_cor, this::ligarCor);
    private ItemProjetoAdapter moldeAdapter;
    private ItemProjetoAdapter tecidoAdapter;
    private String nomeProjeto = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityProjetoBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        NavegacaoInferior.configurar(this, binding.bottomNav, R.id.nav_colaboracao);
        binding.btnVoltar.setOnClickListener(v -> finish());

        idProjeto = getIntent().getIntExtra(EXTRA_ID_PROJETO, -1);
        if (idProjeto == -1) {
            finish();
            return;
        }

        sessaoManager = new SessaoManager(this);
        sincronizadorSupabase = new SincronizadorSupabase(this);
        filaPendentes = new FilaPendentes(this);
        idUtilizadorAtivo = sessaoManager.obterUtilizadorAtivo();

        nomeProjeto = getIntent().getStringExtra(EXTRA_NOME_PROJETO);
        if (nomeProjeto != null) {
            nomeAnteriorRemoto = nomeProjeto.trim();
        }
        binding.tvTitulo.setText(nomeProjeto != null && !nomeProjeto.isEmpty() ? nomeProjeto : "Projeto");

        db = AppDatabase.getInstance(this);
        projetoRepository = new ProjetoRepository(db.projetoDao());
        itemRepository = new ItemRepository(db.itemDao());
        permissaoNotificacoes = new PermissaoNotificacoes(this);

        moldeAdapter = new ItemProjetoAdapter(false, item -> {
            Intent intent = new Intent(this, MoldeActivity.class);
            intent.putExtra(MoldeActivity.EXTRA_ID_MOLDE, item.id);
            startActivity(intent);
        });
        moldeAdapter.setOnItemLongClick(item -> confirmarRemocao("molde", item.nome, () ->
                projetoRepository.removerMolde(item.id, idProjeto, r -> {
                    carregar();
                    removerAssociacaoMoldeSupabase(item.id);
                })));
        binding.rvMoldes.setAdapter(moldeAdapter);

        tecidoAdapter = new ItemProjetoAdapter(true, item -> {
            Intent intent = new Intent(this, TecidoActivity.class);
            intent.putExtra(TecidoActivity.EXTRA_ID_TECIDO, item.id);
            startActivity(intent);
        });
        tecidoAdapter.setOnItemLongClick(item -> confirmarRemocao("tecido", item.nome, () ->
                projetoRepository.removerTecido(item.id, idProjeto, r -> {
                    carregar();
                    sincronizarAssociacaoSupabase(false, "tecido_projeto", "id_tecido", item.nome);
                })));
        binding.rvTecidos.setAdapter(tecidoAdapter);

        binding.rvPorFazer.setAdapter(adapterPorFazer);
        binding.rvFeito.setAdapter(adapterFeito);
        binding.rvCores.setAdapter(adapterCores);

        binding.cardDataEntrega.setOnClickListener(v -> escolherData());
        binding.btnAdicionarPorFazer.setOnClickListener(v -> adicionarItem(false));
        binding.btnAdicionarFeito.setOnClickListener(v -> adicionarItem(true));
        binding.btnTestarNotificacao.setOnClickListener(v -> testarNotificacao());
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
        idUtilizadorAtivo = sessaoManager.obterUtilizadorAtivo();
        carregar();
        executarCicloSincronizacao();
    }

    public static String construirLinkConviteWhatsApp(int idEquipa, String nomeEquipa) {
        Uri.Builder builder = new Uri.Builder()
                .scheme("https")
                .authority("vitoriadesa.github.io")
                .appendPath("Moda")
                .appendPath("convite.html")
                .appendQueryParameter("equipa", String.valueOf(idEquipa));

        if (nomeEquipa != null && !nomeEquipa.trim().isEmpty()) {
            builder.appendQueryParameter("nome", nomeEquipa.trim());
        }
        return builder.build().toString();
    }

    private void executarCicloSincronizacao() {
        sincronizadorSupabase.sincronizarTudo((sucesso, detalhe) -> {
            sincronizarProjetoComSupabase();
            if (sucesso && !isFinishing() && !isDestroyed()) {
                runOnUiThread(this::carregar);
            }
        });
    }

    private void removerAssociacaoMoldeSupabase(int idMolde) {
        DatabaseExecutor.getExecutor().execute(() -> {
            if (db == null) return;
            try {
                Molde m = db.moldeDao().obterPorId(idMolde);
                if (m != null && m.pathDocumentoPDF != null && !m.pathDocumentoPDF.trim().isEmpty()) {
                    String chave = m.pathDocumentoPDF.trim();
                    if (!temInternet()) {
                        filaPendentes.adicionarAssociacaoPendente(
                                false, idProjeto, "molde_projeto", "id_molde", chave
                        );
                        return;
                    }
                    sincronizadorSupabase.alterarAssociacaoDiretoSupabase(
                            false, idProjeto, "molde_projeto", "id_molde", chave
                    );
                }
            } catch (Exception e) {
                Log.e(TAG, "Erro ao remover molde_projeto na Supabase: " + e.getMessage(), e);
            }
        });
    }

    private void sincronizarAssociacaoSupabase(
            boolean adicionar,
            String tabelaAssociacao,
            String colunaFilho,
            String chaveLocal
    ) {
        DatabaseExecutor.getExecutor().execute(() -> {
            if (chaveLocal == null || chaveLocal.trim().isEmpty()) return;
            String chave = chaveLocal.trim();
            if (!temInternet()) {
                filaPendentes.adicionarAssociacaoPendente(
                        adicionar, idProjeto, tabelaAssociacao, colunaFilho, chave
                );
                return;
            }
            try {
                sincronizadorSupabase.alterarAssociacaoDiretoSupabase(
                        adicionar, idProjeto, tabelaAssociacao, colunaFilho, chave
                );
            } catch (Exception e) {
                Log.e(TAG, "Erro em " + tabelaAssociacao + " na Supabase; a enfileirar: " + e.getMessage(), e);
                filaPendentes.adicionarAssociacaoPendente(
                        adicionar, idProjeto, tabelaAssociacao, colunaFilho, chave
                );
            }
        });
    }

    private void sincronizarProjetoComSupabase() {
        DatabaseExecutor.getExecutor().execute(() -> {
            if (!temInternet() || projeto == null) return;
            try {
                String nomeAtual = (projeto.nome != null && !projeto.nome.trim().isEmpty())
                        ? projeto.nome.trim()
                        : (nomeProjeto != null ? nomeProjeto.trim() : "");
                if (nomeAtual.isEmpty()) return;

                String dataIso = null;
                if (projeto.dataEntrega > 0) {
                    SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
                    sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
                    dataIso = sdf.format(new Date(projeto.dataEntrega));
                }

                int idRemoto = encontrarIdProjetoRemoto(nomeAtual, nomeAnteriorRemoto, projeto.idProjeto);

                if (idRemoto > 0) {
                    JSONObject patchBody = new JSONObject();
                    patchBody.put("nome", nomeAtual);
                    if (dataIso != null) {
                        patchBody.put("data_entrega", dataIso);
                    }
                    patchSupabase("projeto", "id_projeto=eq." + idRemoto, patchBody);
                    nomeAnteriorRemoto = nomeAtual;
                } else {
                    JSONObject jsonProjeto = new JSONObject();
                    jsonProjeto.put("nome", nomeAtual);
                    if (projeto.idEquipa > 0) {
                        jsonProjeto.put("id_equipa", projeto.idEquipa);
                    }
                    if (dataIso != null) {
                        jsonProjeto.put("data_entrega", dataIso);
                    }
                    postSupabase("projeto", jsonProjeto);
                    nomeAnteriorRemoto = nomeAtual;
                }
            } catch (Exception e) {
                Log.e(TAG, "Falha ao gravar projeto na Supabase: " + e.getMessage(), e);
            }
        });
    }

    private int encontrarIdProjetoRemoto(String nomeAtual, String nomeAntigo, int idLocal) throws Exception {
        JSONArray todos = getSupabase("projeto", "select=id_projeto,nome");
        for (int i = 0; i < todos.length(); i++) {
            JSONObject obj = todos.getJSONObject(i);
            String nomeRemoto = obj.optString("nome", "").trim();
            if (!nomeAtual.isEmpty() && nomeAtual.equalsIgnoreCase(nomeRemoto)) {
                return obj.optInt("id_projeto", -1);
            }
        }
        if (nomeAntigo != null && !nomeAntigo.trim().isEmpty()) {
            for (int i = 0; i < todos.length(); i++) {
                JSONObject obj = todos.getJSONObject(i);
                String nomeRemoto = obj.optString("nome", "").trim();
                if (nomeAntigo.trim().equalsIgnoreCase(nomeRemoto)) {
                    return obj.optInt("id_projeto", -1);
                }
            }
        }
        for (int i = 0; i < todos.length(); i++) {
            JSONObject obj = todos.getJSONObject(i);
            if (obj.optInt("id_projeto", -1) == idLocal) {
                return idLocal;
            }
        }
        return -1;
    }

    private boolean temInternet() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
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

    private String obterTokenAuth() {
        return SUPABASE_ANON_KEY;
    }

    private JSONArray getSupabase(String tabela, String query) throws Exception {
        String endpoint = SUPABASE_URL + "/rest/v1/" + tabela
                + (query != null && !query.isEmpty() ? "?" + query : "");
        return new JSONArray(executarRequisicao("GET", endpoint, null, obterTokenAuth()));
    }

    private void postSupabase(String tabela, JSONObject payload) throws Exception {
        String endpoint = SUPABASE_URL + "/rest/v1/" + tabela;
        executarRequisicao("POST", endpoint, payload.toString(), obterTokenAuth());
    }

    private void patchSupabase(String tabela, String query, JSONObject payload) throws Exception {
        String endpoint = SUPABASE_URL + "/rest/v1/" + tabela
                + (query != null && !query.isEmpty() ? "?" + query : "");
        executarRequisicao("PATCH", endpoint, payload.toString(), obterTokenAuth());
    }

    private String executarRequisicao(String metodo, String endpoint, String bodyJson, String bearer) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        conn.setRequestMethod(metodo);
        conn.setRequestProperty("apikey", SUPABASE_ANON_KEY);
        conn.setRequestProperty("Authorization", "Bearer " + bearer);
        conn.setRequestProperty("Accept", "application/json");
        if (bodyJson != null) {
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Prefer", "return=minimal");
            conn.setDoOutput(true);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(bodyJson.getBytes(StandardCharsets.UTF_8));
            }
        }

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
            throw new Exception("HTTP " + code + " (" + metodo + " " + endpoint + "): " + sb);
        }
        return sb.toString();
    }

    private void testarNotificacao() {
        if (projeto == null) {
            Toast.makeText(this, "Nenhum projeto selecionado", Toast.LENGTH_SHORT).show();
            return;
        }
        int dias = NotificacaoHelper.diasRestantes(projeto.dataEntrega);
        NotificacaoHelper.mostrar(this, projeto, dias);
        Toast.makeText(this, "Notificação enviada!", Toast.LENGTH_SHORT).show();
    }

    private void carregar() {
        projetoRepository.obterPorId(idProjeto, p -> {
            if (p == null) {
                naUi(this::finish);
                return;
            }
            projeto = p;
            if (nomeAnteriorRemoto.isEmpty() && p.nome != null) {
                nomeAnteriorRemoto = p.nome.trim();
            }
            naUi(this::mostrarCabecalho);

            carregarItens();

            projetoRepository.obterMoldes(idProjeto, l -> naUi(() -> {
                List<ItemProjetoAdapter.Item> itens = new ArrayList<>();
                if (l != null) {
                    for (Molde molde : l) {
                        itens.add(new ItemProjetoAdapter.Item(
                                molde.idMolde,
                                molde.nomeMolde,
                                molde.pathImagem,
                                Silhuetas.paraCategoria(null)
                        ));
                    }
                }
                moldeAdapter.definir(itens);
            }));

            projetoRepository.obterTecidos(idProjeto, l -> naUi(() -> {
                List<ItemProjetoAdapter.Item> itens = new ArrayList<>();
                if (l != null) {
                    for (Tecido tecido : l) {
                        itens.add(new ItemProjetoAdapter.Item(
                                tecido.idTecido,
                                tecido.nome,
                                tecido.pathImagem,
                                R.drawable.bg_placeholder_tecido
                        ));
                    }
                }
                tecidoAdapter.definir(itens);
            }));

            projetoRepository.obterCores(idProjeto, l -> naUi(() -> adapterCores.setLista(l)));
        });
    }

    private void carregarItens() {
        itemRepository.obterPorProjeto(idProjeto, itens -> {
            List<Item> porFazer = new ArrayList<>();
            List<Item> feito = new ArrayList<>();
            for (Item i : itens) {
                (i.concluido ? feito : porFazer).add(i);
            }
            naUi(() -> {
                adapterPorFazer.setLista(porFazer);
                adapterFeito.setLista(feito);
            });
        });
    }

    private void mostrarCabecalho() {
        binding.tvTitulo.setText(projeto.nome);
        mostrarData();
    }

    private void mostrarData() {
        if (projeto.dataEntrega <= 0) {
            binding.tvDataEntrega.setText("Definir");
            binding.tvContagemDias.setText("Define uma data de entrega para receberes lembretes.");
            return;
        }

        binding.tvDataEntrega.setText(new SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
                .format(new Date(projeto.dataEntrega)));

        int dias = NotificacaoHelper.diasRestantes(projeto.dataEntrega);
        String texto;
        if (dias > 1) {
            texto = "Faltam " + dias + " dias até à entrega. Mãos à obra!";
        } else if (dias == 1) {
            texto = "Falta 1 dia até à entrega. Mãos à obra!";
        } else if (dias == 0) {
            texto = "A entrega é hoje! Mãos à obra!";
        } else {
            texto = "A data de entrega já passou.";
        }
        binding.tvContagemDias.setText(texto);
    }

    private void escolherData() {
        if (projeto == null) return;

        Calendar inicial = Calendar.getInstance();
        if (projeto.dataEntrega > 0) {
            inicial.setTimeInMillis(projeto.dataEntrega);
        }

        new DatePickerDialog(this, (picker, ano, mes, dia) -> {
            Calendar escolhida = Calendar.getInstance();
            escolhida.clear();
            escolhida.set(ano, mes, dia);
            projeto.dataEntrega = escolhida.getTimeInMillis();

            projetoRepository.atualizarDataProjeto(idProjeto, projeto.dataEntrega, r -> naUi(() -> {
                mostrarData();
                permissaoNotificacoes.pedirSeNecessario(null);
                LembreteScheduler.agendar(this);
                sincronizarProjetoComSupabase();
            }));
        }, inicial.get(Calendar.YEAR), inicial.get(Calendar.MONTH),
                inicial.get(Calendar.DAY_OF_MONTH)).show();
    }

    private void adicionarItem(boolean concluido) {
        Dialogos.pedirTexto(this, "Novo item", "Descrição", "", TEXTO, texto ->
                itemRepository.inserir(new Item(idProjeto, texto, concluido), id -> {
                    carregarItens();
                    DatabaseExecutor.getExecutor().execute(() -> {
                        if (!temInternet()) {
                            filaPendentes.adicionarItemPendente(idProjeto, texto, concluido);
                            return;
                        }
                        try {
                            sincronizadorSupabase.enviarItemDiretoSupabase(idProjeto, texto, concluido);
                        } catch (Exception e) {
                            Log.e(TAG, "Erro ao enviar item na Supabase; a enfileirar: " + e.getMessage(), e);
                            filaPendentes.adicionarItemPendente(idProjeto, texto, concluido);
                        }
                    });
                }));
    }

    private void ligarTarefa(View v, Item item) {
        ((TextView) v.findViewById(R.id.tvConteudoItem)).setText(item.conteudo);

        v.setOnClickListener(x -> {
            boolean novoEstado = !item.concluido;
            itemRepository.atualizarConcluido(item.idItem, novoEstado, r -> {
                carregarItens();
                DatabaseExecutor.getExecutor().execute(() -> {
                    if (!temInternet()) {
                        filaPendentes.adicionarConcluidoItemPendente(idProjeto, item.conteudo, novoEstado);
                        return;
                    }
                    try {
                        sincronizadorSupabase.atualizarConcluidoItemDiretoSupabase(
                                idProjeto, item.conteudo, novoEstado
                        );
                    } catch (Exception e) {
                        Log.e(TAG, "Erro ao atualizar concluído na Supabase; a enfileirar: " + e.getMessage(), e);
                        filaPendentes.adicionarConcluidoItemPendente(idProjeto, item.conteudo, novoEstado);
                    }
                });
            });
        });

        v.setOnLongClickListener(x -> {
            Dialogos.confirmar(this, "Eliminar item",
                    "Queres eliminar \"" + item.conteudo + "\"?",
                    () -> itemRepository.eliminar(item, r -> {
                        carregarItens();
                        DatabaseExecutor.getExecutor().execute(() -> {
                            if (!temInternet()) {
                                filaPendentes.adicionarEliminarItemPendente(idProjeto, item.conteudo);
                                return;
                            }
                            try {
                                sincronizadorSupabase.eliminarItemDiretoSupabase(idProjeto, item.conteudo);
                            } catch (Exception e) {
                                Log.e(TAG, "Erro ao eliminar item na Supabase; a enfileirar: " + e.getMessage(), e);
                                filaPendentes.adicionarEliminarItemPendente(idProjeto, item.conteudo);
                            }
                        });
                    }));
            return true;
        });
    }

    private void ligarCor(View v, Cor cor) {
        CorUtil.mostrar(v, cor.codigoHex);

        v.setOnLongClickListener(x -> {
            confirmarRemocao("cor", cor.codigoHex, () ->
                    projetoRepository.removerCor(cor.idCor, idProjeto, r -> {
                        carregar();
                        sincronizarAssociacaoSupabase(false, "cor_projeto", "id_cor", cor.codigoHex);
                    }));
            return true;
        });
    }

    private void naUi(Runnable acao) {
        if (!isFinishing() && !isDestroyed()) {
            runOnUiThread(acao);
        }
    }

    private void confirmarRemocao(String tipo, String nome, Runnable acao) {
        Dialogos.confirmar(this, "Remover " + tipo,
                "Queres remover \"" + nome + "\" deste projeto?", "Remover", acao);
    }
}