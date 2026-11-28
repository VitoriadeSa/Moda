package pt.ubi.di.pdm.modadebolsa.ui;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;

import pt.ubi.di.pdm.modadebolsa.R;

/**
 * Mostra as páginas de um PDF numa lista vertical, desenhadas sob demanda.
 *
 * O PdfRenderer só deixa ter UMA página aberta de cada vez e não é thread-safe, por isso
 * qulquer acesso a ele passa pelo mesmo executor de uma só thread (fornecido por quem
 * criou o renderer). A altura de cada item é calculada de antemão a partir do tamanho real
 * da página, para a lista não "saltar" quando as imagens chegam.
 */
public class PdfPaginaAdapter extends RecyclerView.Adapter<PdfPaginaAdapter.VH> {

    private final PdfRenderer renderer;
    private final int[] larguras;
    private final int[] alturas;
    private final int larguraPx;
    private final ExecutorService executor;
    private final Handler principal = new Handler(Looper.getMainLooper());
    private final LruCache<Integer, Bitmap> cache;
    private volatile boolean parado;

    public PdfPaginaAdapter(PdfRenderer renderer, int[] larguras, int[] alturas,
                            int larguraPx, ExecutorService executor) {
        this.renderer = renderer;
        this.larguras = larguras;
        this.alturas = alturas;
        this.larguraPx = larguraPx;
        this.executor = executor;
        int maximo = (int) (Runtime.getRuntime().maxMemory() / 8);   // 1/8 da memória da app
        this.cache = new LruCache<Integer, Bitmap>(maximo) {
            @Override
            protected int sizeOf(Integer chave, Bitmap bitmap) {
                return bitmap.getByteCount();
            }
        };
    }

    static class VH extends RecyclerView.ViewHolder {
        final ImageView imagem;
        Future<?> tarefa;
        int pagina = -1;

        VH(ImageView imagem) {
            super(imagem);
            this.imagem = imagem;
        }
    }

    @NonNull @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH((ImageView) LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_pdf_pagina, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int posicao) {
        int altura = Math.max(1, Math.round(larguraPx * (float) alturas[posicao] / larguras[posicao]));
        ViewGroup.LayoutParams lp = holder.imagem.getLayoutParams();
        lp.height = altura;
        holder.imagem.setLayoutParams(lp);

        holder.pagina = posicao;
        Bitmap emCache = cache.get(posicao);
        if (emCache != null) {
            holder.imagem.setImageBitmap(emCache);
            return;
        }

        holder.imagem.setImageDrawable(null);   // fundo branco do layout até a página chegar
        try {
            holder.tarefa = executor.submit(() -> {
                if (parado) return;
                Bitmap b = renderizar(posicao, larguraPx, altura);
                if (b == null) return;
                cache.put(posicao, b);
                principal.post(() -> {
                    if (!parado && holder.pagina == posicao) holder.imagem.setImageBitmap(b);
                });
            });
        } catch (RejectedExecutionException ignorar) {
            // o ecrã está a fechar
        }
    }

    @Override
    public void onViewRecycled(@NonNull VH holder) {
        // Se a página ainda não começou a ser desenhada, não vale a pena desenhá-la
        if (holder.tarefa != null) holder.tarefa.cancel(false);
        holder.tarefa = null;
        holder.pagina = -1;
    }

    @Override
    public int getItemCount() {
        return larguras.length;
    }

    /** Chamar quando o ecrã fecha: as tarefas que ainda estão na fila deixam de desenhar. */
    public void parar() {
        parado = true;
    }

    /** Só corre na thread do executor. */
    private Bitmap renderizar(int posicao, int w, int h) {
        PdfRenderer.Page pagina = null;
        try {
            pagina = renderer.openPage(posicao);
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            b.eraseColor(Color.WHITE);
            pagina.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            return b;
        } catch (Exception e) {
            return null;   // renderer já fechado, sem memória, etc.
        } finally {
            if (pagina != null) pagina.close();
        }
    }
}
