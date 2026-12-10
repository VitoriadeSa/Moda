package pt.ubi.di.pdm.modadebolsa;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.snackbar.Snackbar;

import pt.ubi.di.pdm.modadebolsa.data.CategoriaMolde;
import pt.ubi.di.pdm.modadebolsa.data.Molde;
import pt.ubi.di.pdm.modadebolsa.data.repository.DatabaseExecutor;
import pt.ubi.di.pdm.modadebolsa.data.repository.RepositoryProvider;
import pt.ubi.di.pdm.modadebolsa.databinding.ActivityMoldeBinding;
import pt.ubi.di.pdm.modadebolsa.databinding.ItemCaracteristicaBinding;
import pt.ubi.di.pdm.modadebolsa.ui.ImagemUtil;
import pt.ubi.di.pdm.modadebolsa.ui.PdfUtil;
import pt.ubi.di.pdm.modadebolsa.ui.RecentesStore;
import pt.ubi.di.pdm.modadebolsa.ui.SeletorProjeto;
import pt.ubi.di.pdm.modadebolsa.ui.Silhuetas;

/** Página de um molde: imagem, dificuldade, tamanhos, créditos e exportação do PDF. */
public class MoldeActivity extends AppCompatActivity {

    private static final String TAG = "MoldeSync";
    public static final String EXTRA_ID_MOLDE = "idMolde";

    private ActivityMoldeBinding binding;
    private Molde molde;
    private SincronizadorSupabase sincronizadorSupabase;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMoldeBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        sincronizadorSupabase = new SincronizadorSupabase(this);

        binding.btnVoltar.setOnClickListener(v -> finish());
        binding.btnExportar.setOnClickListener(v -> exportarPdf());

        int idMolde = getIntent().getIntExtra(EXTRA_ID_MOLDE, -1);
        if (idMolde == -1) {
            finish();
            return;
        }

        RepositoryProvider repos = new RepositoryProvider(this);

        // 1.º o molde, 2.º a sua categoria (dá a silhueta usada quando não há imagem)
        repos.getMoldeRepository().obterPorId(idMolde, m -> {
            if (m == null) {
                runOnUiThread(this::finish);
                return;
            }
            repos.getCategoriaMoldeRepository().obterPorId(m.idCategoria,
                    categoria -> runOnUiThread(() -> mostrar(m, categoria)));
        });

        binding.btnAdicionarProjeto.setOnClickListener(v -> {
            if (molde == null) return;
            SeletorProjeto.mostrar(this, repos.getProjetoRepository(), projeto ->
                    repos.getProjetoRepository().adicionarMolde(molde.idMolde, projeto.idProjeto, id -> {
                        runOnUiThread(() -> Snackbar.make(binding.getRoot(),
                                SeletorProjeto.mensagem(id, projeto, "Molde"),
                                Snackbar.LENGTH_LONG).show());
                        DatabaseExecutor.getExecutor().execute(() -> {
                            if (!sincronizadorSupabase.temInternet()) return;
                            try {
                                String chaveMolde = molde.pathDocumentoPDF != null
                                        ? molde.pathDocumentoPDF.trim()
                                        : "";
                                if (!chaveMolde.isEmpty()) {
                                    sincronizadorSupabase.alterarAssociacaoDiretoSupabase(
                                            true, projeto.idProjeto, "molde_projeto", "id_molde", chaveMolde
                                    );
                                }
                            } catch (Exception e) {
                                Log.e(TAG, "Erro ao associar molde a projeto: " + e.getMessage(), e);
                            }
                        });
                    }));
        });
    }

    private void mostrar(Molde m, CategoriaMolde categoria) {
        if (isFinishing() || isDestroyed()) return;
        molde = m;

        RecentesStore.registar(this, RecentesStore.MOLDES, m.idMolde);

        binding.tvNomeMolde.setText(m.nomeMolde);
        ImagemUtil.carregar(binding.ivMolde, m.pathImagem,
                Silhuetas.paraCategoria(categoria != null ? categoria.nomeCategoria : null));

        configurarPreviewPdf(m);

        linha(binding.rowDificuldade, R.string.molde_dificuldade, m.dificuldade);
        linha(binding.rowTamanhos, R.string.molde_tamanhos, m.tamanhos);

        boolean temCreditos = m.creditos != null && !m.creditos.trim().isEmpty();
        binding.blocoCreditos.setVisibility(temCreditos ? View.VISIBLE : View.GONE);
        binding.tvCreditos.setText(m.creditos);

        binding.btnExportar.setEnabled(PdfUtil.temPdf(m));
    }

    /** Mostra a linha só se houver valor. */
    private void linha(ItemCaracteristicaBinding row, int rotuloRes, String valor) {
        boolean ha = valor != null && !valor.trim().isEmpty();
        row.getRoot().setVisibility(ha ? View.VISIBLE : View.GONE);
        row.tvRotulo.setText(rotuloRes);
        row.tvValor.setText(valor);
    }

    // ------------------------------------------------------------------
    // Pré-visualização do PDF
    // ------------------------------------------------------------------

    /**
     * Se o molde tem PDF, a imagem (e a etiqueta "Ver PDF") abre o preview de todas as páginas.
     * Sem imagem própria, a imagem passa a ser a 1.ª página do PDF.
     */
    private void configurarPreviewPdf(Molde m) {
        boolean temPdf = PdfUtil.temPdf(m);
        binding.tvVerPdf.setVisibility(temPdf ? View.VISIBLE : View.GONE);
        if (!temPdf) return;

        View.OnClickListener abrirPreview = v -> {
            Intent i = new Intent(this, PdfPreviewActivity.class);
            i.putExtra(PdfPreviewActivity.EXTRA_ID_MOLDE, m.idMolde);
            startActivity(i);
            overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left);
        };
        binding.ivMolde.setOnClickListener(abrirPreview);
        binding.tvVerPdf.setOnClickListener(abrirPreview);

        boolean semImagem = !ImagemUtil.temImagem(this, m.pathImagem);
        if (semImagem) {
            PdfUtil.carregarMiniatura(this, m, 480, bitmap -> {
                if (isFinishing() || isDestroyed()) return;
                binding.ivMolde.setBackgroundColor(0xFFF3EEF8);
                binding.ivMolde.setImageBitmap(bitmap);
            });
        }
    }

    // ------------------------------------------------------------------
    // PDF: exportar para Transferências/ModaDeBolsa e oferecer abrir
    // ------------------------------------------------------------------

    private void exportarPdf() {
        if (molde == null) return;
        if (!PdfUtil.temPdf(molde)) {
            Snackbar.make(binding.getRoot(), R.string.pdf_sem_pdf, Snackbar.LENGTH_LONG).show();
            return;
        }

        binding.btnExportar.setEnabled(false);
        binding.btnExportar.setText(R.string.pdf_a_exportar);

        PdfUtil.exportar(this, molde, new PdfUtil.Callback() {
            @Override
            public void onSucesso(Uri uri, boolean jaExistia) {
                if (isFinishing() || isDestroyed()) return;
                restaurarBotao();
                Snackbar.make(binding.getRoot(),
                                jaExistia ? R.string.pdf_ja_guardado : R.string.pdf_guardado,
                                Snackbar.LENGTH_LONG)
                        .setAction(R.string.pdf_abrir, v -> PdfUtil.abrir(MoldeActivity.this, uri))
                        .show();
            }

            @Override
            public void onErro(String mensagem) {
                if (isFinishing() || isDestroyed()) return;
                restaurarBotao();
                Snackbar.make(binding.getRoot(),
                        getString(R.string.pdf_erro, mensagem), Snackbar.LENGTH_LONG).show();
            }
        });
    }

    private void restaurarBotao() {
        binding.btnExportar.setEnabled(true);
        binding.btnExportar.setText(R.string.pdf_exportar);
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right);
    }
}