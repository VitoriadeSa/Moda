package pt.ubi.di.pdm.modadebolsa.ui;

import androidx.annotation.DrawableRes;

import pt.ubi.di.pdm.modadebolsa.R;

/** Silhueta usada como imagem de uma categoria e de placeholder dos seus moldes. */
public final class Silhuetas {

    private Silhuetas() { }

    @DrawableRes
    public static int paraCategoria(String nomeCategoria) {
        switch (TextoUtil.normalizar(nomeCategoria)) {
            case "calcas":
                return R.drawable.sil_calca;
            case "saias":
                return R.drawable.sil_saia;
            case "t-shirts":
            case "t-shirt":
            case "tshirts":
                return R.drawable.sil_tshirt;
            default:
                return R.drawable.sil_blusa;
        }
    }

    /**
     * Imagem (png em app/src/main/assets/categorias/) usada no ecrã de categorias.
     * Devolve null se a categoria não tiver imagem; nesse caso usa-se a silhueta.
     */
    public static String imagemCategoria(String nomeCategoria) {
        switch (TextoUtil.normalizar(nomeCategoria)) {
            case "saias":
                return "asset:categorias/saia-plissada.png";
            case "calcas":
                return "asset:categorias/calcas-straight-leg.png";
            case "t-shirts":
            case "t-shirt":
            case "tshirts":
                return "asset:categorias/tshirt-basica.png";
            case "blusas":
                return "asset:categorias/blusa-folhos.png";
            default:
                return null;
        }
    }
}
