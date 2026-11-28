package pt.ubi.di.pdm.modadebolsa;

import android.graphics.pdf.PdfRenderer;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import pt.ubi.di.pdm.modadebolsa.data.Molde;
import pt.ubi.di.pdm.modadebolsa.data.repository.RepositoryProvider;
import pt.ubi.di.pdm.modadebolsa.databinding.ActivityPdfPreviewBinding;
import pt.ubi.di.pdm.modadebolsa.ui.PdfPaginaAdapter;
import pt.ubi.di.pdm.modadebolsa.ui.PdfUtil;

/** Pré-visualização, dentro da app, de todas as páginas do PDF de um molde. */
public class PdfPreviewActivity extends AppCompatActivity {

    public static final String EXTRA_ID_MOLDE = "idMolde";

    private ActivityPdfPreviewBinding binding;

    /** Qualquer acesso ao PdfRenderer e ao descritor passa por esta thread. */
    private final ExecutorService renderExecutor = Executors.newSingleThreadExecutor();
    private ParcelFileDescriptor pfd;
    private PdfRenderer renderer;
    private PdfPaginaAdapter adapter;
    private int totalPaginas;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityPdfPreviewBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        binding.btnVoltar.setOnClickListener(v -> finish());

        int idMolde = getIntent().getIntExtra(EXTRA_ID_MOLDE, -1);
        if (idMolde == -1) {
            finish();
            return;
        }

        new RepositoryProvider(this).getMoldeRepository().obterPorId(idMolde,
                molde -> runOnUiThread(() -> aoReceberMolde(molde)));
    }

    private void aoReceberMolde(Molde molde) {
        if (isFinishing() || isDestroyed()) return;

        if (molde == null || !PdfUtil.temPdf(molde)) {
            mostrarErro(getString(R.string.pdf_sem_pdf));
            return;
        }
        binding.tvTituloPdf.setText(molde.nomeMolde);

        PdfUtil.prepararFicheiro(this, molde, new PdfUtil.FicheiroCallback() {
            @Override
            public void onPronto(File ficheiro) {
                if (isFinishing() || isDestroyed()) return;
                abrirRenderer(ficheiro);
            }

            @Override
            public void onErro(String mensagem) {
                if (isFinishing() || isDestroyed()) return;
                mostrarErro(getString(R.string.pdf_preview_erro, mensagem));
            }
        });
    }

    /** Abre o PDF e mede todas as páginas, fora da thread principal. */
    private void abrirRenderer(File ficheiro) {
        renderExecutor.execute(() -> {
            ParcelFileDescriptor descritor = null;
            try {
                descritor = ParcelFileDescriptor.open(ficheiro, ParcelFileDescriptor.MODE_READ_ONLY);
                PdfRenderer r = new PdfRenderer(descritor);

                int n = r.getPageCount();
                if (n == 0) {
                    r.close();
                    throw new IOException("PDF sem páginas");
                }

                int[] larguras = new int[n];
                int[] alturas = new int[n];
                for (int i = 0; i < n; i++) {
                    PdfRenderer.Page p = r.openPage(i);
                    larguras[i] = p.getWidth();
                    alturas[i] = p.getHeight();
                    p.close();
                }

                pfd = descritor;
                renderer = r;
                runOnUiThread(() -> mostrarPaginas(r, larguras, alturas));
            } catch (Exception e) {
                if (descritor != null) {
                    try { descritor.close(); } catch (IOException ignorar) { }
                }
                String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                runOnUiThread(() -> mostrarErro(getString(R.string.pdf_preview_erro, msg)));
            }
        });
    }

    private void mostrarPaginas(PdfRenderer r, int[] larguras, int[] alturas) {
        if (isFinishing() || isDestroyed()) return;

        totalPaginas = larguras.length;
        float densidade = getResources().getDisplayMetrics().density;
        // largura do ecrã menos o padding horizontal (12dp de cada lado) da lista
        int larguraPx = getResources().getDisplayMetrics().widthPixels - Math.round(24 * densidade);

        adapter = new PdfPaginaAdapter(r, larguras, alturas, larguraPx, renderExecutor);
        binding.rvPaginas.setAdapter(adapter);
        binding.rvPaginas.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView rv, int dx, int dy) {
                atualizarContador();
            }
        });

        binding.progresso.setVisibility(View.GONE);
        binding.rvPaginas.setVisibility(View.VISIBLE);
        binding.tvPagina.setVisibility(View.VISIBLE);
        binding.tvPagina.setText(getString(R.string.pdf_pagina_de, 1, totalPaginas));
    }

    private void atualizarContador() {
        RecyclerView.LayoutManager lm = binding.rvPaginas.getLayoutManager();
        if (!(lm instanceof LinearLayoutManager)) return;
        int pos = ((LinearLayoutManager) lm).findFirstVisibleItemPosition();
        if (pos < 0) return;
        binding.tvPagina.setText(getString(R.string.pdf_pagina_de, pos + 1, totalPaginas));
    }

    private void mostrarErro(String mensagem) {
        binding.progresso.setVisibility(View.GONE);
        binding.rvPaginas.setVisibility(View.GONE);
        binding.tvPagina.setVisibility(View.GONE);
        binding.tvErro.setText(mensagem);
        binding.tvErro.setVisibility(View.VISIBLE);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (adapter != null) adapter.parar();
        // Fechar o renderer na mesma thread que o usa, depois das tarefas que ainda estão na fila
        renderExecutor.execute(() -> {
            try { if (renderer != null) renderer.close(); } catch (Exception ignorar) { }
            try { if (pfd != null) pfd.close(); } catch (IOException ignorar) { }
        });
        renderExecutor.shutdown();
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right);
    }
}
