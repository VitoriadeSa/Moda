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
}
