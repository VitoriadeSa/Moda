package pt.ubi.di.pdm.modadebolsa;

import android.os.Bundle;
import android.util.Log;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.snackbar.Snackbar;

import pt.ubi.di.pdm.modadebolsa.data.CaracteristicasTecido;
import pt.ubi.di.pdm.modadebolsa.data.Tecido;
import pt.ubi.di.pdm.modadebolsa.data.repository.DatabaseExecutor;
import pt.ubi.di.pdm.modadebolsa.data.repository.RepositoryProvider;
import pt.ubi.di.pdm.modadebolsa.databinding.ActivityTecidoBinding;
import pt.ubi.di.pdm.modadebolsa.databinding.ItemCaracteristicaBinding;
import pt.ubi.di.pdm.modadebolsa.ui.ImagemUtil;
import pt.ubi.di.pdm.modadebolsa.ui.RecentesStore;
import pt.ubi.di.pdm.modadebolsa.ui.SeletorProjeto;

/** Página de detalhe de um tecido: imagem, nome e ficha de características. */
public class TecidoActivity extends AppCompatActivity {

    private static final String TAG = "TecidoSync";
    public static final String EXTRA_ID_TECIDO = "idTecido";

    private Tecido tecido;
    private SincronizadorSupabase sincronizadorSupabase;
    private ActivityTecidoBinding binding;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityTecidoBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        sincronizadorSupabase = new SincronizadorSupabase(this);

        binding.btnVoltar.setOnClickListener(v -> finish());

        int idTecido = getIntent().getIntExtra(EXTRA_ID_TECIDO, -1);
        if (idTecido == -1) {
            finish();
            return;
        }

        RepositoryProvider repos = new RepositoryProvider(this);

        // 1.º o tecido, 2.º a ficha de características a que ele aponta
        repos.getTecidoRepository().obterPorId(idTecido, t -> {
            if (t == null) {
                runOnUiThread(this::finish);
                return;
            }
            repos.getCaracteristicasTecidoRepository().obterPorId(
                    t.idCaracteristicasTecido,
                    caracteristicas -> runOnUiThread(() -> mostrar(t, caracteristicas)));
        });

        binding.btnAdicionarProjeto.setOnClickListener(v -> {
            if (tecido == null) return;
            SeletorProjeto.mostrar(this, repos.getProjetoRepository(), projeto ->
                    repos.getProjetoRepository().adicionarTecido(tecido.idTecido, projeto.idProjeto, id -> {
                        runOnUiThread(() -> Snackbar.make(binding.getRoot(),
                                SeletorProjeto.mensagem(id, projeto, "Tecido"),
                                Snackbar.LENGTH_LONG).show());
                        DatabaseExecutor.getExecutor().execute(() -> {
                            if (!sincronizadorSupabase.temInternet()) return;
                            try {
                                String chaveTecido = tecido.nome != null ? tecido.nome.trim() : "";
                                if (!chaveTecido.isEmpty()) {
                                    sincronizadorSupabase.alterarAssociacaoDiretoSupabase(
                                            true, projeto.idProjeto, "tecido_projeto", "id_tecido", chaveTecido
                                    );
                                }
                            } catch (Exception e) {
                                Log.e(TAG, "Erro ao associar tecido a projeto: " + e.getMessage(), e);
                            }
                        });
                    }));
        });
    }

    private void mostrar(Tecido t, CaracteristicasTecido c) {
        if (isFinishing() || isDestroyed()) return;
        tecido = t;

        binding.tvNomeTecido.setText(t.nome);
        RecentesStore.registar(this, RecentesStore.TECIDOS, t.idTecido);
        ImagemUtil.carregar(binding.ivTecido, t.pathImagem, R.drawable.bg_placeholder_tecido);

        // Ordem igual à do wireframe
        linha(binding.rowComposicao, R.string.filtro_composicao, c == null ? null : c.composicao);
        linha(binding.rowDurabilidade, R.string.filtro_durabilidade, c == null ? null : c.durabilidade);
        linha(binding.rowElasticidade, R.string.filtro_elasticidade, c == null ? null : c.elasticidade);
        linha(binding.rowAmarrotabilidade, R.string.filtro_amarrotabilidade, c == null ? null : c.amarrotabilidade);
        linha(binding.rowTransparencia, R.string.filtro_transparencia, c == null ? null : c.transparencia);
        linha(binding.rowCaimento, R.string.filtro_caimento, c == null ? null : c.caimento);
    }

    private void linha(ItemCaracteristicaBinding row, int rotuloRes, String valor) {
        row.tvRotulo.setText(rotuloRes);
        row.tvValor.setText(valor == null || valor.isEmpty() ? "—" : valor);
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right);
    }
}