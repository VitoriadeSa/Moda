package pt.ubi.di.pdm.modadebolsa;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import pt.ubi.di.pdm.modadebolsa.data.AppDatabase;
import pt.ubi.di.pdm.modadebolsa.data.Cor;
import pt.ubi.di.pdm.modadebolsa.data.repository.CorRepository;
import pt.ubi.di.pdm.modadebolsa.data.repository.DatabaseExecutor;
import pt.ubi.di.pdm.modadebolsa.data.repository.ProjetoRepository;
import pt.ubi.di.pdm.modadebolsa.databinding.ActivityCirculoCoresBinding;
import pt.ubi.di.pdm.modadebolsa.ui.CorUtil;
import pt.ubi.di.pdm.modadebolsa.ui.Dialogos;
import pt.ubi.di.pdm.modadebolsa.ui.ListaAdapter;
import pt.ubi.di.pdm.modadebolsa.ui.NavegacaoInferior;
import pt.ubi.di.pdm.modadebolsa.ui.SeletorProjeto;

public class CirculoCoresActivity extends AppCompatActivity {

    private static final String TAG = "CirculoCoresSync";
    private static final String SUPABASE_URL = "https://vjqvzvoijendzefjpfbp.supabase.co";
    private static final String SUPABASE_ANON_KEY = "sb_publishable_TTBDalIlfgb0pzXIq5Bnrw_eXrnQgM6";

    private CorRepository corRepository;
    private ProjetoRepository projetoRepository;
    private SessaoManager sessaoManager;
    private SincronizadorSupabase sincronizadorSupabase;
    private ListaAdapter<Cor> adapterGuardadas;
    private TextView tvCoresGuardadas;

    private String hexAtual;
    private ActivityCirculoCoresBinding binding;

    // Modo de seleção
    private boolean modoSelecao = false;
    private final Set<Integer> selecionadas = new HashSet<>();
    private List<Cor> listaAtual = new ArrayList<>();

    // Impede que sincronização e eliminação corram em simultâneo
    private final AtomicBoolean aSincronizar = new AtomicBoolean(false);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityCirculoCoresBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        AppDatabase db = AppDatabase.getInstance(this);
        corRepository = new CorRepository(db.corDao());
        projetoRepository = new ProjetoRepository(db.projetoDao());
        sessaoManager = new SessaoManager(this);
        sincronizadorSupabase = new SincronizadorSupabase(this);

        tvCoresGuardadas = findViewById(R.id.tvCoresGuardadas);

        binding.ivLogoTop.setOnClickListener(v -> NavegacaoInferior.irParaInicio(this));

        CirculoCoresView roda = new CirculoCoresView(this);
        ((FrameLayout) findViewById(R.id.containerColorWheel)).addView(roda);
        roda.setOnColorChangeListener(this::mostrarCor);
        mostrarCor(roda.getColor());

        adapterGuardadas = new ListaAdapter<>(R.layout.layout_cor, this::ligarCor);
        ((RecyclerView) findViewById(R.id.rvCoresGuardadas)).setAdapter(adapterGuardadas);

        findViewById(R.id.btnGuardarCor).setOnClickListener(v -> guardarCor());

        findViewById(R.id.btnCancelarSelecao).setOnClickListener(v -> sairModoSelecao());
        findViewById(R.id.btnSelecionarTudo).setOnClickListener(v -> selecionarTudo());
        findViewById(R.id.btnEliminarSelecionadas).setOnClickListener(v -> eliminarSelecionadas());

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (modoSelecao) {
                    sairModoSelecao();
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });

        NavegacaoInferior.configurar(this, findViewById(R.id.bottomNav), R.id.nav_cores);
        // O carregamento e a sincronização são feitos no onResume (corre a seguir ao onCreate)
    }

    @Override
    protected void onResume() {
        super.onResume();
        carregarCores();
        sincronizarCores();
    }

    private void mostrarCor(int cor) {
        hexAtual = String.format("#%06X", 0xFFFFFF & cor);
        CorUtil.mostrar(findViewById(R.id.layoutCor), hexAtual);
    }

    // ------------------------------------------------------------------
    // Guardar / carregar
    // ------------------------------------------------------------------

    // Guarda sempre primeiro na BD local; se houver rede, a sincronização envia para a Supabase
    private void guardarCor() {
        String hex = hexAtual;
        corRepository.obterPorHex(hex, existente -> {
            if (existente != null) {
                naUi(() -> toast("Esta cor já está guardada."));
                return;
            }
            corRepository.inserir(new Cor(hex, false), id -> {
                naUi(() -> toast("Cor guardada!"));
                carregarCores();
                sincronizarCores();
            });
        });
    }

    private void carregarCores() {
        corRepository.obterTodas(lista -> naUi(() -> {
            listaAtual = lista != null ? lista : new ArrayList<>();

            // Remove da seleção cores que já não existem
            Set<Integer> ids = new HashSet<>();
            for (Cor c : listaAtual) ids.add(c.idCor);
            selecionadas.retainAll(ids);

            adapterGuardadas.setLista(listaAtual);
            tvCoresGuardadas.setText(listaAtual.isEmpty()
                    ? "Cores guardadas: nenhuma ainda" : "Cores guardadas");
            atualizarBarra();
        }));
    }

    // ------------------------------------------------------------------
    // Sincronização
    // ------------------------------------------------------------------

    private void sincronizarCores() {
        if (!aSincronizar.compareAndSet(false, true)) return;
        DatabaseExecutor.getExecutor().execute(() -> {
            if (!temInternet()) {
                aSincronizar.set(false);
                return;
            }
            try {
                enviarCoresEmFalta();
            } catch (Exception e) {
                Log.e(TAG, "Falha ao enviar cores: " + e.getMessage(), e);
            }
            // O callback é sempre chamado (sucesso, erro ou sem rede)
            sincronizadorSupabase.sincronizarTudo((sucesso, detalhe) -> {
                aSincronizar.set(false);
                if (sucesso) naUi(this::carregarCores);
            });
        });
    }

    // Envia para a Supabase as cores locais que lá não existem (corre no executor)
    private void enviarCoresEmFalta() throws Exception {
        JSONArray remotos = getSupabase("cor", "select=codigo_hex");
        Set<String> hexRemotos = new HashSet<>();
        for (int i = 0; i < remotos.length(); i++) {
            String hex = remotos.getJSONObject(i).optString("codigo_hex", "");
            if (!hex.isEmpty()) hexRemotos.add(hex.toLowerCase(Locale.ROOT));
        }
        for (Cor c : corRepository.obterTodasSync()) {
            if (hexRemotos.contains(c.codigoHex.toLowerCase(Locale.ROOT))) continue;
            try {
                JSONObject json = new JSONObject();
                json.put("codigo_hex", c.codigoHex);
                json.put("nome", c.nome != null ? c.nome : c.codigoHex);
                json.put("favorito", c.favorito);
                sincronizadorSupabase.post("cor", json);
            } catch (Exception e) {
                Log.e(TAG, "Falha ao enviar cor " + c.codigoHex + ": " + e.getMessage());
            }
        }
    }

    // ------------------------------------------------------------------
    // Ligação de cada item da lista
    // ------------------------------------------------------------------

    private void ligarCor(View v, Cor cor) {
        CorUtil.mostrar(v, cor.codigoHex);

        CheckBox cb = v.findViewById(R.id.cbSelecionar);
        cb.setVisibility(modoSelecao ? View.VISIBLE : View.GONE);
        cb.setChecked(selecionadas.contains(cor.idCor));

        v.setOnLongClickListener(x -> {
            if (!modoSelecao) entrarModoSelecao(cor);
            return true;
        });

        v.setOnClickListener(x -> {
            if (modoSelecao) {
                alternar(cor);
                return;
            }
            SeletorProjeto.mostrar(this, projetoRepository, projeto ->
                    projetoRepository.adicionarCor(cor.idCor, projeto.idProjeto, id -> {
                        naUi(() -> toast(SeletorProjeto.mensagem(id, projeto, "Cor")));
                        DatabaseExecutor.getExecutor().execute(() -> {
                            if (!temInternet()) return;
                            try {
                                sincronizadorSupabase.alterarAssociacaoDiretoSupabase(
                                        true, projeto.idProjeto, "cor_projeto", "id_cor", cor.codigoHex);
                            } catch (Exception e) {
                                Log.e(TAG, "Erro ao associar cor a projeto: " + e.getMessage(), e);
                            }
                        });
                    }));
        });
    }

    // ------------------------------------------------------------------
    // Modo de seleção
    // ------------------------------------------------------------------

    private void entrarModoSelecao(Cor inicial) {
        modoSelecao = true;
        selecionadas.clear();
        selecionadas.add(inicial.idCor);
        atualizarModo();
    }

    private void sairModoSelecao() {
        modoSelecao = false;
        selecionadas.clear();
        atualizarModo();
    }

    private void alternar(Cor cor) {
        if (!selecionadas.remove(cor.idCor)) selecionadas.add(cor.idCor);
        atualizarModo();
    }

    private void selecionarTudo() {
        if (selecionadas.size() == listaAtual.size()) {
            selecionadas.clear();            // já está tudo selecionado: desseleciona
        } else {
            for (Cor c : listaAtual) selecionadas.add(c.idCor);
        }
        atualizarModo();
    }

    private void atualizarModo() {
        adapterGuardadas.setLista(listaAtual);   // força o rebind e atualiza as checkboxes
        atualizarBarra();
    }

    private void atualizarBarra() {
        findViewById(R.id.barraSelecao).setVisibility(modoSelecao ? View.VISIBLE : View.GONE);
        ((TextView) findViewById(R.id.tvContagemSelecao))
                .setText(selecionadas.size() + " selecionadas");
    }

    // ------------------------------------------------------------------
    // Eliminar (só com rede: Supabase primeiro, depois local)
    // ------------------------------------------------------------------

    private void eliminarSelecionadas() {
        if (selecionadas.isEmpty()) {
            toast("Nenhuma cor selecionada.");
            return;
        }
        List<Cor> escolhidas = new ArrayList<>();
        for (Cor c : listaAtual) {
            if (selecionadas.contains(c.idCor)) escolhidas.add(c);
        }
        final boolean todas = escolhidas.size() == listaAtual.size();

        Dialogos.confirmar(this, "Eliminar cores",
                "Queres eliminar " + escolhidas.size() + " cor(es)?",
                () -> executarEliminacao(escolhidas, todas));
    }

    private void executarEliminacao(List<Cor> escolhidas, boolean todas) {
        if (!temInternet()) {
            toast("Precisas de rede para eliminar cores.");
            return;
        }
        if (!aSincronizar.compareAndSet(false, true)) {
            toast("A sincronizar... tenta novamente daqui a pouco.");
            return;
        }

        DatabaseExecutor.getExecutor().execute(() -> {
            // 1) Supabase primeiro; guarda só os ids que tiveram sucesso
            List<Integer> apagadas = new ArrayList<>();
            for (Cor c : escolhidas) {
                try {
                    sincronizadorSupabase.delete("cor",
                            "codigo_hex=eq." + URLEncoder.encode(c.codigoHex, "UTF-8"));
                    apagadas.add(c.idCor);
                } catch (Exception e) {
                    Log.e(TAG, "Erro ao eliminar cor remota " + c.codigoHex + ": " + e.getMessage(), e);
                }
            }

            final int falhadas = escolhidas.size() - apagadas.size();
            if (apagadas.isEmpty()) {
                aSincronizar.set(false);
                naUi(() -> toast("Não foi possível eliminar as cores. Tenta novamente."));
                return;
            }

            // 2) Local, via repository, só o que saiu da Supabase
            CorRepository.OnUpdateCallback depois = r -> {
                aSincronizar.set(false);
                naUi(() -> {
                    toast(falhadas == 0 ? "Cores eliminadas."
                            : "Eliminadas. " + falhadas + " não foram eliminadas.");
                    sairModoSelecao();
                });
                carregarCores();
            };
            if (todas && falhadas == 0) corRepository.eliminarTodas(depois);
            else corRepository.eliminarPorIds(apagadas, depois);
        });
    }

    // ------------------------------------------------------------------
    // Utilitários
    // ------------------------------------------------------------------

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
        if (sessaoManager != null && sessaoManager.obterAccessToken() != null
                && !sessaoManager.obterAccessToken().isEmpty()) {
            return sessaoManager.obterAccessToken();
        }
        return SUPABASE_ANON_KEY;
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

    private void naUi(Runnable acao) {
        if (!isFinishing() && !isDestroyed()) {
            runOnUiThread(acao);
        }
    }

    private void toast(String texto) {
        Toast.makeText(this, texto, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right);
    }
}