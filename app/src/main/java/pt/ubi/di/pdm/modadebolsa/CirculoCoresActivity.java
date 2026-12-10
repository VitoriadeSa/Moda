package pt.ubi.di.pdm.modadebolsa;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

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

        NavegacaoInferior.configurar(this, findViewById(R.id.bottomNav), R.id.nav_cores);
        carregarCores();
        sincronizarCoresComSupabase(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        carregarCores();
        sincronizarCoresComSupabase(false);

        sincronizadorSupabase.sincronizarTudo((sucesso, detalhe) -> {
            if (sucesso && !isFinishing()) {
                runOnUiThread(this::carregarCores);
            }
        });
    }

    private void mostrarCor(int cor) {
        hexAtual = String.format("#%06X", 0xFFFFFF & cor);
        CorUtil.mostrar(findViewById(R.id.layoutCor), hexAtual);
    }

    // Guarda sempre primeiro na BD local; se houver rede, tenta enviar para a Supabase
    private void guardarCor() {
        String hex = hexAtual;

        corRepository.obterPorHex(hex, existente -> {
            if (existente != null) {
                naUi(() -> toast("Esta cor já está guardada."));
                return;
            }
            Cor novaCor = new Cor(hex, false);
            corRepository.inserir(novaCor, id -> {
                naUi(() -> toast("Cor guardada!"));
                carregarCores();
                sincronizarCoresComSupabase(false);
            });
        });
    }

    private void carregarCores() {
        corRepository.obterTodas(lista -> naUi(() -> {
            adapterGuardadas.setLista(lista);
            tvCoresGuardadas.setText(lista == null || lista.isEmpty()
                    ? "Cores guardadas: nenhuma ainda" : "Cores guardadas");
        }));
    }

    private void sincronizarCoresComSupabase(boolean avisarSeFalhar) {
        DatabaseExecutor.getExecutor().execute(() -> {
            if (!temInternet()) {
                if (avisarSeFalhar) {
                    naUi(() -> toast("Sem rede. A usar dados locais."));
                }
                return;
            }

            try {
                corRepository.obterTodas(coresLocais -> {
                    if (coresLocais == null) return;
                    for (Cor c : coresLocais) {
                        try {
                            JSONObject json = new JSONObject();
                            json.put("codigo_hex", c.codigoHex);
                            json.put("nome", c.nome != null ? c.nome : c.codigoHex);
                            json.put("favorito", c.favorito);
                            postSupabase("cor", json);
                        } catch (Exception ignored) {
                            // Mantém resiliência se um registo já existir ou falhar temporariamente
                        }
                    }
                });

                JSONArray remotos = getSupabase("cor", "select=id_cor,nome,codigo_hex,favorito");
                corRepository.obterTodas(listaAtual -> {
                    for (int i = 0; i < remotos.length(); i++) {
                        try {
                            JSONObject obj = remotos.getJSONObject(i);
                            String hex = obj.optString("codigo_hex", "");
                            boolean fav = obj.optBoolean("favorito", false);
                            if (hex.isEmpty()) continue;

                            boolean jaExiste = false;
                            if (listaAtual != null) {
                                for (Cor local : listaAtual) {
                                    if (hex.equalsIgnoreCase(local.codigoHex)) {
                                        jaExiste = true;
                                        break;
                                    }
                                }
                            }
                            if (!jaExiste) {
                                corRepository.inserir(new Cor(hex, fav), null);
                            }
                        } catch (Exception ignored) {
                        }
                    }
                    carregarCores();
                });
            } catch (Exception e) {
                if (avisarSeFalhar) {
                    naUi(() -> toast("Falha de rede na sincronização."));
                }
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

    private void naUi(Runnable acao) {
        if (!isFinishing() && !isDestroyed()) {
            runOnUiThread(acao);
        }
    }

    private void ligarCor(View v, Cor cor) {
        CorUtil.mostrar(v, cor.codigoHex);

        v.setOnLongClickListener(x -> {
            Dialogos.confirmar(this, "Eliminar cor",
                    "Queres eliminar a cor \"" + cor.codigoHex + "\"?",
                    () -> corRepository.eliminar(cor, r -> carregarCores()));
            return true;
        });

        v.setOnClickListener(x ->
                SeletorProjeto.mostrar(this, projetoRepository, projeto ->
                        projetoRepository.adicionarCor(cor.idCor, projeto.idProjeto, id -> {
                            naUi(() -> toast(SeletorProjeto.mensagem(id, projeto, "Cor")));
                            DatabaseExecutor.getExecutor().execute(() -> {
                                if (!temInternet()) return;
                                try {
                                    sincronizadorSupabase.alterarAssociacaoDiretoSupabase(
                                            true, projeto.idProjeto, "cor_projeto", "id_cor", cor.codigoHex
                                    );
                                } catch (Exception e) {
                                    Log.e(TAG, "Erro ao associar cor a projeto: " + e.getMessage(), e);
                                }
                            });
                        })));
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