package pt.ubi.di.pdm.modadebolsa.ui;

import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import pt.ubi.di.pdm.modadebolsa.R;
import pt.ubi.di.pdm.modadebolsa.data.Molde;

/**
 * Exportação (download) e visualização dos PDFs dos moldes.
 *
 * Origem do PDF, conforme o valor de Molde.pathDocumentoPDF:
 *   "asset:moldes/x.pdf"  -> pasta assets da app
 *   "https://..."         -> descarregado da internet
 *   outro                 -> ficheiro local (absoluto, ou relativo a filesDir)
 *
 * O destino é Transferências/ModaDeBolsa (MediaStore). Como o minSdk é 29, não é preciso
 * pedir permissões de armazenamento, e o ficheiro fica visível para qualquer leitor de PDF.
 */
public final class PdfUtil {

    public interface Callback {
        /** @param jaExistia true se o PDF já tinha sido exportado antes (não foi copiado outra vez) */
        void onSucesso(Uri uri, boolean jaExistia);

        void onErro(String mensagem);
    }

    private static final String PASTA = "ModaDeBolsa";
    private static final String CAMINHO_RELATIVO = Environment.DIRECTORY_DOWNLOADS + "/" + PASTA;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler PRINCIPAL = new Handler(Looper.getMainLooper());

    private PdfUtil() { }

    public static boolean temPdf(Molde molde) {
        return molde != null && molde.pathDocumentoPDF != null
                && !molde.pathDocumentoPDF.trim().isEmpty();
    }

    /** Copia o PDF do molde para Transferências/ModaDeBolsa. Os callbacks correm na thread principal. */
    public static void exportar(Context ctx, Molde molde, Callback cb) {
        Context app = ctx.getApplicationContext();
        IO.execute(() -> {
            try {
                if (!temPdf(molde)) throw new IOException("sem PDF");

                String nomeFicheiro = nomeSeguro(molde.nomeMolde) + ".pdf";

                Uri existente = procurar(app, nomeFicheiro);
                if (existente != null) {
                    PRINCIPAL.post(() -> cb.onSucesso(existente, true));
                    return;
                }

                try (InputStream in = abrirOrigem(app, molde.pathDocumentoPDF)) {
                    Uri destino = guardar(app, nomeFicheiro, in);
                    PRINCIPAL.post(() -> cb.onSucesso(destino, false));
                }
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                PRINCIPAL.post(() -> cb.onErro(msg));
            }
        });
    }

    /** Abre o PDF numa aplicação leitora de PDF. */
    public static void abrir(Context ctx, Uri uri) {
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, "application/pdf");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            ctx.startActivity(i);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(ctx, R.string.pdf_sem_leitor, Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------------------------------------

    // ------------------------------------------------------------------
    // Pré-visualização (PdfRenderer precisa de um ficheiro local, não de um stream)
    // ------------------------------------------------------------------

    public interface FicheiroCallback {
        void onPronto(File ficheiro);

        void onErro(String mensagem);
    }

    public interface MiniaturaCallback {
        void onPronta(Bitmap bitmap);
    }

    /** Garante um ficheiro local com o PDF do molde. Os callbacks correm na thread principal. */
    public static void prepararFicheiro(Context ctx, Molde molde, FicheiroCallback cb) {
        Context app = ctx.getApplicationContext();
        IO.execute(() -> {
            try {
                File f = ficheiroLocal(app, molde);
                PRINCIPAL.post(() -> cb.onPronto(f));
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                PRINCIPAL.post(() -> cb.onErro(msg));
            }
        });
    }

    /**
     * Desenha a 1.ª página do PDF numa imagem com a largura pedida (altura proporcional).
     * Se algo falhar não chama o callback: quem pede mantém a imagem que já tinha.
     */
    public static void carregarMiniatura(Context ctx, Molde molde, int larguraPx,
                                         MiniaturaCallback cb) {
        Context app = ctx.getApplicationContext();
        IO.execute(() -> {
            ParcelFileDescriptor pfd = null;
            PdfRenderer renderer = null;
            PdfRenderer.Page pagina = null;
            try {
                File f = ficheiroLocal(app, molde);
                pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
                renderer = new PdfRenderer(pfd);
                if (renderer.getPageCount() == 0) return;

                pagina = renderer.openPage(0);
                int w = Math.max(1, larguraPx);
                int h = Math.max(1, Math.round(w * (float) pagina.getHeight() / pagina.getWidth()));
                Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                bmp.eraseColor(Color.WHITE);   // o PdfRenderer não pinta o fundo
                pagina.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                PRINCIPAL.post(() -> cb.onPronta(bmp));
            } catch (Exception ignorar) {
                // fica a silhueta da categoria
            } finally {
                if (pagina != null) pagina.close();
                if (renderer != null) renderer.close();
                if (pfd != null) {
                    try { pfd.close(); } catch (IOException ignorar) { }
                }
            }
        });
    }

    /** Devolve um ficheiro local legível com o PDF (copia de assets / descarrega, se preciso). */
    private static File ficheiroLocal(Context ctx, Molde molde) throws IOException {
        if (!temPdf(molde)) throw new IOException("sem PDF");
        String p = molde.pathDocumentoPDF.trim();
        boolean asset = p.startsWith(ImagemUtil.PREFIXO_ASSET);
        boolean web = p.startsWith("https://") || p.startsWith("http://");

        if (!asset && !web) {   // ficheiro local: usa-se onde está
            File f = new File(p);
            if (!f.isAbsolute()) f = new File(ctx.getFilesDir(), p);
            if (!f.exists()) throw new FileNotFoundException(f.getName());
            return f;
        }

        File pasta = new File(ctx.getCacheDir(), "pdf");
        if (!pasta.exists() && !pasta.mkdirs()) throw new IOException("sem cache");
        File destino = new File(pasta, "molde_" + molde.idMolde + ".pdf");

        if (web && destino.length() > 0) return destino;   // já descarregado antes

        // Copia para um temporário e só depois substitui: nunca fica um PDF a meio
        File tmp = new File(pasta, destino.getName() + ".tmp");
        try (InputStream in = abrirOrigem(ctx, p);
             OutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } catch (IOException | RuntimeException e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw e;
        }
        Files.move(tmp.toPath(), destino.toPath(), StandardCopyOption.REPLACE_EXISTING);
        return destino;
    }

    private static InputStream abrirOrigem(Context ctx, String path) throws IOException {
        String p = path.trim();

        if (p.startsWith(ImagemUtil.PREFIXO_ASSET)) {
            return ctx.getAssets().open(p.substring(ImagemUtil.PREFIXO_ASSET.length()));
        }

        if (p.startsWith("https://") || p.startsWith("http://")) {
            HttpURLConnection c = (HttpURLConnection) new URL(p).openConnection();
            c.setConnectTimeout(10_000);
            c.setReadTimeout(20_000);
            c.connect();
            if (c.getResponseCode() != HttpURLConnection.HTTP_OK) {
                int codigo = c.getResponseCode();
                c.disconnect();
                throw new IOException("HTTP " + codigo);
            }
            return c.getInputStream();
        }

        File f = new File(p);
        if (!f.isAbsolute()) f = new File(ctx.getFilesDir(), p);
        return new FileInputStream(f);
    }

    private static Uri guardar(Context ctx, String nomeFicheiro, InputStream in) throws IOException {
        ContentResolver r = ctx.getContentResolver();

        ContentValues v = new ContentValues();
        v.put(MediaStore.Downloads.DISPLAY_NAME, nomeFicheiro);
        v.put(MediaStore.Downloads.MIME_TYPE, "application/pdf");
        v.put(MediaStore.Downloads.RELATIVE_PATH, CAMINHO_RELATIVO);
        v.put(MediaStore.Downloads.IS_PENDING, 1);   // invisível para outras apps até terminar

        Uri uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new IOException("não foi possível criar o ficheiro");

        try (OutputStream out = r.openOutputStream(uri)) {
            if (out == null) throw new IOException("não foi possível escrever o ficheiro");
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } catch (IOException | RuntimeException e) {
            r.delete(uri, null, null);   // não deixar um PDF a meio
            throw e;
        }

        v.clear();
        v.put(MediaStore.Downloads.IS_PENDING, 0);
        r.update(uri, v, null, null);
        return uri;
    }

    /** Procura um PDF com este nome já exportado por esta app. */
    private static Uri procurar(Context ctx, String nomeFicheiro) {
        String selecao = MediaStore.Downloads.DISPLAY_NAME + "=? AND "
                + MediaStore.Downloads.RELATIVE_PATH + " LIKE ?";
        String[] args = {nomeFicheiro, CAMINHO_RELATIVO + "%"};

        try (Cursor c = ctx.getContentResolver().query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Downloads._ID}, selecao, args, null)) {
            if (c != null && c.moveToFirst()) {
                return ContentUris.withAppendedId(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0));
            }
        }
        return null;
    }

    /** "Calças Wide Leg" -> "Calcas_Wide_Leg" */
    private static String nomeSeguro(String nome) {
        String s = java.text.Normalizer.normalize(nome == null ? "molde" : nome,
                java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        s = s.replaceAll("[^A-Za-z0-9]+", "_").replaceAll("^_+|_+$", "");
        return s.isEmpty() ? "molde" : s;
    }
}
