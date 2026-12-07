package pt.ubi.di.pdm.modadebolsa.ui;

import android.content.Context;
import android.net.Uri;
import android.util.Log;
import android.widget.ImageView;

import androidx.annotation.DrawableRes;

import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestBuilder;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class ImagemUtil {

    /** Prefixo para imagens que vêm da pasta assets, ex: "asset:tecidos/algodao.jpg". */
    public static final String PREFIXO_ASSET = "asset:";

    private static final String[] EXTENSOES = {".jpg", ".jpeg", ".png", ".webp"};
    private static final Map<String, String> RESOLVIDOS = new ConcurrentHashMap<>();
    private static final String SEM_IMAGEM = "";

    /**
     * Procura a imagem de um caminho "asset:..." tolerando a extensão (.jpg/.jpeg/.png/.webp)
     * e, se não existir na pasta indicada, na pasta-mãe (ex.: moldes/ em vez de moldes/previews/) e numa pasta com o
     * mesmo nome na raiz dos assets (ex.: previews/ em vez de moldes/previews/).
     * Para ficheiros normais só verifica se existem.
     *
     * @return o caminho que realmente existe, ou null se não foi encontrado
     */
    public static String resolver(Context ctx, String path) {
        if (path == null || path.trim().isEmpty()) return null;
        String guardado = RESOLVIDOS.get(path);
        if (guardado != null) return guardado.isEmpty() ? null : guardado;

        String encontrado = null;
        if (path.startsWith(PREFIXO_ASSET)) {
            String rel = path.substring(PREFIXO_ASSET.length());
            int barra = rel.lastIndexOf('/');
            String pasta = barra >= 0 ? rel.substring(0, barra) : "";
            String nome = barra >= 0 ? rel.substring(barra + 1) : rel;
            int ponto = nome.lastIndexOf('.');
            String base = ponto > 0 ? nome.substring(0, ponto) : nome;

            java.util.List<String> pastas = new java.util.ArrayList<>();
            pastas.add(pasta);
            int barraPai = pasta.lastIndexOf('/');
            if (barraPai >= 0) pastas.add(pasta.substring(0, barraPai));
            // pasta com o mesmo nome mas na raiz dos assets (ex.: assets/previews/)
            if (barraPai >= 0) pastas.add(pasta.substring(barraPai + 1));

            procura:
            for (String dir : pastas) {
                String prefixo = dir.isEmpty() ? "" : dir + "/";
                if (assetExiste(ctx, prefixo + nome)) {
                    encontrado = PREFIXO_ASSET + prefixo + nome;
                    break;
                }
                for (String ext : EXTENSOES) {
                    if (assetExiste(ctx, prefixo + base + ext)) {
                        encontrado = PREFIXO_ASSET + prefixo + base + ext;
                        break procura;
                    }
                }
            }

            if (encontrado == null) {
                // Ajuda a diagnosticar: mostra o que existe de facto nos assets
                for (String dir : pastas) {
                    Log.w("ImagemUtil", "Conteúdo de assets/" + dir + ": " + listar(ctx, dir));
                }
                Log.w("ImagemUtil", "Conteúdo de assets/ (raiz): " + listar(ctx, ""));
            }
        } else {
            File f = new File(path);
            if (!f.isAbsolute()) f = new File(ctx.getFilesDir(), path);
            if (f.exists()) encontrado = path;
        }

        if (encontrado == null) Log.w("ImagemUtil", "Imagem não encontrada: " + path);
        else if (!encontrado.equals(path)) Log.i("ImagemUtil", path + " -> " + encontrado);
        RESOLVIDOS.put(path, encontrado == null ? SEM_IMAGEM : encontrado);
        return encontrado;
    }

    private static String listar(Context ctx, String dir) {
        try {
            String[] ficheiros = ctx.getAssets().list(dir);
            return ficheiros == null ? "[]" : java.util.Arrays.toString(ficheiros);
        } catch (IOException e) {
            return "(erro a listar)";
        }
    }

    private static boolean assetExiste(Context ctx, String rel) {
        try (InputStream is = ctx.getAssets().open(rel)) {
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** true se existe mesmo uma imagem para este caminho (ver {@link #resolver}). */
    public static boolean temImagem(Context ctx, String path) {
        return resolver(ctx, path) != null;
    }

    public static void carregar(ImageView iv, String path) {
        carregar(iv, path, 0);
    }

    /**
     * @param placeholder drawable mostrado enquanto carrega, se o caminho for vazio
     *                    ou se a imagem não existir (0 = nenhum)
     */
    public static void carregar(ImageView iv, String path, @DrawableRes int placeholder) {
        if (path == null || path.trim().isEmpty()) {
            Glide.with(iv).clear(iv);
            if (placeholder != 0) {
                iv.setImageResource(placeholder);
            } else {
                iv.setImageDrawable(null);
            }
            return;
        }

        String real = resolver(iv.getContext(), path);
        if (real == null) {
            Glide.with(iv).clear(iv);
            if (placeholder != 0) iv.setImageResource(placeholder);
            else iv.setImageDrawable(null);
            return;
        }
        path = real;

        RequestBuilder<android.graphics.drawable.Drawable> pedido;

        if (path.startsWith(PREFIXO_ASSET)) {
            Uri uri = Uri.parse("file:///android_asset/"
                    + path.substring(PREFIXO_ASSET.length()));
            pedido = Glide.with(iv).load(uri);
        } else {
            File f = new File(path);
            if (!f.isAbsolute()) {
                f = new File(iv.getContext().getFilesDir(), path);
            }
            pedido = Glide.with(iv).load(f);
        }

        if (placeholder != 0) {
            pedido = pedido.placeholder(placeholder).error(placeholder);
        }
        pedido.into(iv);
    }
}
