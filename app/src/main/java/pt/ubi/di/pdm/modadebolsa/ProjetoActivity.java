package pt.ubi.di.pdm.modadebolsa;

import android.app.DatePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.text.InputType;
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
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import pt.ubi.di.pdm.modadebolsa.data.AppDatabase;
import pt.ubi.di.pdm.modadebolsa.data.Cor;
import pt.ubi.di.pdm.modadebolsa.data.Item;
import pt.ubi.di.pdm.modadebolsa.data.Molde;
import pt.ubi.di.pdm.modadebolsa.data.Projeto;
import pt.ubi.di.pdm.modadebolsa.data.Tecido;
import pt.ubi.di.pdm.modadebolsa.data.repository.DatabaseExecutor;
import pt.ubi.di.pdm.modadebolsa.data.repository.ItemRepository;
import pt.ubi.di.pdm.modadebolsa.data.repository.ProjetoRepository;
import pt.ubi.di.pdm.modadebolsa.data.repository.UtilizadorRepository;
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

    public static final String EXTRA_ID_PROJETO = "idProjeto";
    public static final String EXTRA_NOME_PROJETO = "nomeProjeto";

    private static final String SUPABASE_URL = "https://vjqvzvoijendzefjpfbp.supabase.co";
    private static final String SUPABASE_ANON_KEY = "sb_publishable_TTBDalIlfgb0pzXIq5Bnrw_eXrnQgM6";

    private static final int TEXTO =
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
    private static final int EMAIL =
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS;

    private @NonNull ActivityProjetoBinding binding;
    private int idProjeto;
    private int idUtilizadorAtivo;
    private volatile Projeto projeto;

    private ProjetoRepository projetoRepository;
    private ItemRepository itemRepository;
    private UtilizadorRepository utilizadorRepository;
    private SessaoManager sessaoManager;
    private SupabaseAuth supabaseAuth;
    private PermissaoNotificacoes permissaoNotificacoes;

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
        supabaseAuth = new SupabaseAuth(this);
        idUtilizadorAtivo = sessaoManager.obterUtilizadorAtivo();

        nomeProjeto = getIntent().getStringExtra(EXTRA_NOME_PROJETO);
        binding.tvTitulo.setText(nomeProjeto != null && !nomeProjeto.isEmpty() ? nomeProjeto : "Projeto");

        AppDatabase db = AppDatabase.getInstance(this);
        projetoRepository = new ProjetoRepository(db.projetoDao());
        itemRepository = new ItemRepository(db.itemDao());
        utilizadorRepository = new UtilizadorRepository(db.utilizadorDao());

        permissaoNotificacoes = new PermissaoNotificacoes(this);

        moldeAdapter = new ItemProjetoAdapter(false, item -> {
            Intent intent = new Intent(this, MoldeActivity.class);
            intent.putExtra(MoldeActivity.EXTRA_ID_MOLDE, item.id);
            startActivity(intent);
        });
        moldeAdapter.setOnItemLongClick(item -> confirmarRemocao("molde", item.nome, () ->
                projetoRepository.removerMolde(item.id, idProjeto, r -> carregar())));
        binding.rvMoldes.setAdapter(moldeAdapter);

        tecidoAdapter = new ItemProjetoAdapter(true, item -> {
            Intent intent = new Intent(this, TecidoActivity.class);
            intent.putExtra(TecidoActivity.EXTRA_ID_TECIDO, item.id);
            startActivity(intent);
        });
        tecidoAdapter.setOnItemLongClick(item -> confirmarRemocao("tecido", item.nome, () ->
                projetoRepository.removerTecido(item.id, idProjeto, r -> carregar())));
        binding.rvTecidos.setAdapter(tecidoAdapter);

        binding.rvPorFazer.setAdapter(adapterPorFazer);
        binding.rvFeito.setAdapter(adapterFeito);
        binding.rvCores.setAdapter(adapterCores);

        binding.cardDataEntrega.setOnClickListener(v -> escolherData());
        binding.btnAdicionarPorFazer.setOnClickListener(v -> adicionarItem(false));
        binding.btnAdicionarFeito.setOnClickListener(v -> adicionarItem(true));
        binding.btnTestarNotificacao.setOnClickListener(v -> testarNotificacao());

        // Se tiveres um botão no layout para convidar membro, descomenta e ajusta o id:
        // binding.btnConvidarMembro.setOnClickListener(v -> abrirDialogoConvidarMembro());
    }

    public void abrirDialogoConvidarMembro() {
        Dialogos.pedirTexto(
                this,
                "Convidar membro para a equipa",
                "Email do utilizador",
                "",
                EMAIL,
                this::convidarMembroNaSupabase
        );
    }

    private void convidarMembroNaSupabase(String emailConvidado) {
        DatabaseExecutor.getExecutor().execute(() -> {
            if (!temInternet()) {
                naUi(() -> Toast.makeText(
                        this,
                        "Sem ligação à internet. Convidar membro requer Supabase.",
                        Toast.LENGTH_SHORT
                ).show());
                return;
            }

            if (projeto == null || projeto.idEquipa <= 0) {
                naUi(() -> Toast.makeText(
                        this,
                        "Este projeto não tem equipa associada.",
                        Toast.LENGTH_SHORT
                ).show());
                return;
            }

            try {
                String emailLimpo = emailConvidado == null ? "" : emailConvidado.trim().toLowerCase(Locale.ROOT);
                if (emailLimpo.isEmpty()) {
                    naUi(() -> Toast.makeText(this, "Indica um email válido.", Toast.LENGTH_SHORT).show());
                    return;
                }

                String encodedEmail = URLEncoder.encode(emailLimpo, StandardCharsets.UTF_8.name());
                JSONArray perfis = getSupabase(
                        "perfil_utilizador",
                        "select=id_utilizador,email&email=eq." + encodedEmail
                );

                if (perfis.length() == 0) {
                    naUi(() -> Toast.makeText(
                            this,
                            "Não existe perfil na Supabase com esse email.",
                            Toast.LENGTH_SHORT
                    ).show());
                    return;
                }

                String uuidUtilizador = perfis.getJSONObject(0).getString("id_utilizador");

                JSONObject membro = new JSONObject();
                membro.put("id_utilizador", uuidUtilizador);
                membro.put("id_equipa", projeto.idEquipa);

                postSupabase("membro_equipa", membro);

                naUi(() -> Toast.makeText(
                        this,
                        "Membro adicionado à equipa com sucesso!",
                        Toast.LENGTH_SHORT
                ).show());
            } catch (Exception e) {
                naUi(() -> Toast.makeText(
                        this,
                        "Erro ao convidar membro: " + e.getMessage(),
                        Toast.LENGTH_SHORT
                ).show());
            }
        });
    }

    private void sincronizarProjetoComSupabase() {
        DatabaseExecutor.getExecutor().execute(() -> {
            if (!temInternet() || projeto == null) return;
            try {
                JSONObject jsonProjeto = new JSONObject();
                jsonProjeto.put("nome", projeto.nome);
                if (projeto.idEquipa > 0) {
                    jsonProjeto.put("id_equipa", projeto.idEquipa);
                }
                if (projeto.dataEntrega > 0) {
                    String dataIso = new SimpleDateFormat("yyyy-MM-dd", Locale.US)
                            .format(new Date(projeto.dataEntrega));
                    jsonProjeto.put("data_entrega", dataIso);
                }
                postSupabase("projeto", jsonProjeto);
            } catch (Exception ignored) {
            }
        });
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
        conn.disconnect();
        if (code < 200 || code >= 300) {
            throw new Exception("HTTP " + code);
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
            throw new Exception("HTTP " + code);
        }
        return new JSONArray(sb.toString());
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

    @Override
    protected void onResume() {
        super.onResume();
        idUtilizadorAtivo = sessaoManager.obterUtilizadorAtivo();
        carregar();
        sincronizarProjetoComSupabase();
    }

    private void carregar() {
        projetoRepository.obterPorId(idProjeto, p -> {
            if (p == null) {
                naUi(this::finish);
                return;
            }
            projeto = p;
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
                itemRepository.inserir(new Item(idProjeto, texto, concluido),
                        id -> carregarItens()));
    }

    private void ligarTarefa(View v, Item item) {
        ((TextView) v.findViewById(R.id.tvConteudoItem)).setText(item.conteudo);

        v.setOnClickListener(x -> itemRepository.atualizarConcluido(
                item.idItem, !item.concluido, r -> carregarItens()));

        v.setOnLongClickListener(x -> {
            Dialogos.confirmar(this, "Eliminar item",
                    "Queres eliminar \"" + item.conteudo + "\"?",
                    () -> itemRepository.eliminar(item, r -> carregarItens()));
            return true;
        });
    }

    private void ligarCor(View v, Cor cor) {
        CorUtil.mostrar(v, cor.codigoHex);

        v.setOnLongClickListener(x -> {
            confirmarRemocao("cor", cor.codigoHex, () ->
                    projetoRepository.removerCor(cor.idCor, idProjeto, r -> carregar()));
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