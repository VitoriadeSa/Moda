package pt.ubi.di.pdm.modadebolsa;

import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.text.InputType;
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
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;

import pt.ubi.di.pdm.modadebolsa.data.Equipa;
import pt.ubi.di.pdm.modadebolsa.data.repository.DatabaseExecutor;
import pt.ubi.di.pdm.modadebolsa.data.repository.EquipaRepository;
import pt.ubi.di.pdm.modadebolsa.data.repository.RepositoryProvider;
import pt.ubi.di.pdm.modadebolsa.databinding.ActivityColaboracaoBinding;
import pt.ubi.di.pdm.modadebolsa.ui.EquipaAdapter;
import pt.ubi.di.pdm.modadebolsa.ui.NavegacaoInferior;

public class ColaboracaoActivity extends AppCompatActivity {

    // Alinhado com a configuração do SupabaseAuth
    private static final String SUPABASE_URL = "https://vjqvzvoijendzefjpfbp.supabase.co";
    private static final String SUPABASE_ANON_KEY = "sb_publishable_TTBDalIlfgb0pzXIq5Bnrw_eXrnQgM6";

    public static final String EXTRA_ID_EQUIPA = "idEquipa";
    public static final String EXTRA_NOME_EQUIPA = "nomeEquipa";

    private @NonNull ActivityColaboracaoBinding binding;

    private EquipaRepository equipaRepository;
    private SupabaseAuth supabaseAuth;
    private SessaoManager sessaoManager;
    private EquipaAdapter adapter;
    private int idUtilizador;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityColaboracaoBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        supabaseAuth = new SupabaseAuth(this);
        sessaoManager = new SessaoManager(this);

        NavegacaoInferior.configurar(this, binding.bottomNav, R.id.nav_colaboracao);
        binding.ivLogoTop.setOnClickListener(v -> NavegacaoInferior.irParaInicio(this));

        equipaRepository = new RepositoryProvider(this).getEquipaRepository();
        idUtilizador = sessaoManager.obterUtilizadorAtivo();

        adapter = new EquipaAdapter(

                // Clique numa equipa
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

                // Menu: editar e eliminar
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

        // Botão "+" para criar nova equipa
        binding.fabNovaEquipa.setOnClickListener(v -> mostrarDialogoNovaEquipa());

        // Botão de logout
        binding.fabLogout.setOnClickListener(v -> confirmarLogout());
    }

    // Recarrega sempre que o ecrã volta a ficar visível e sincroniza quando houver rede
    @Override
    protected void onResume() {
        super.onResume();
        idUtilizador = sessaoManager.obterUtilizadorAtivo();
        carregarEquipas();
        sincronizarEquipasComSupabase();
    }

    // ---------- Logout ----------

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

    // ---------- Carregar a lista ----------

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

    // ---------- Nova equipa (offline-first) ----------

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
        EditText input = criarCampoNome(equipa.nome);

        new AlertDialog.Builder(this)
                .setTitle("Editar nome")
                .setView(envolver(input))
                .setPositiveButton("Guardar", (dialog, which) -> {
                    String nome = input.getText().toString().trim();
                    if (nome.isEmpty()) {
                        Toast.makeText(this, "O nome não pode estar vazio.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    equipaRepository.atualizarNome(equipa.idEquipa, nome, r -> carregarEquipas());
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void confirmarEliminarEquipa(Equipa equipa) {
        new AlertDialog.Builder(this)
                .setTitle("Eliminar equipa")
                .setMessage("Queres eliminar \"" + equipa.nome + "\"? " +
                        "Os projetos desta equipa também serão eliminados.")
                .setPositiveButton("Eliminar", (dialog, which) ->
                        equipaRepository.eliminar(equipa, r -> carregarEquipas()))
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // ---------- Sincronização com Supabase (com resiliência a falha de rede) ----------

    private void enviarEquipaSupabase(String nomeEquipa) {
        DatabaseExecutor.getExecutor().execute(() -> {
            if (!temInternet()) {
                return;
            }
            try {
                JSONObject json = new JSONObject();
                json.put("nome", nomeEquipa);
                postSupabase("equipa", json);
            } catch (Exception ignored) {
                // Falha de rede ou política RLS: a equipa já está guardada no Room
            }
        });
    }

    private void sincronizarEquipasComSupabase() {
        DatabaseExecutor.getExecutor().execute(() -> {
            if (!temInternet()) {
                return;
            }
            try {
                JSONArray remotos = getSupabase("equipa", "select=id_equipa,nome");
                equipaRepository.obterTodas(locais -> {
                    for (int i = 0; i < remotos.length(); i++) {
                        try {
                            JSONObject obj = remotos.getJSONObject(i);
                            String nomeRemoto = obj.optString("nome", "").trim();
                            if (nomeRemoto.isEmpty()) {
                                continue;
                            }

                            boolean existe = false;
                            if (locais != null) {
                                for (Equipa local : locais) {
                                    if (nomeRemoto.equalsIgnoreCase(local.nome)) {
                                        existe = true;
                                        break;
                                    }
                                }
                            }
                            if (!existe) {
                                equipaRepository.inserir(new Equipa(nomeRemoto), idInserido -> {
                                    if (idUtilizador != -1 && idInserido > 0) {
                                        equipaRepository.adicionarMembro(idUtilizador, (int) idInserido, null);
                                    }
                                });
                            }
                        } catch (Exception ignored) {
                        }
                    }
                    carregarEquipas();
                });
            } catch (Exception ignored) {
                // Falha de rede: mantém a lista local intacta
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

    // ---------- Auxiliares dos diálogos ----------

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