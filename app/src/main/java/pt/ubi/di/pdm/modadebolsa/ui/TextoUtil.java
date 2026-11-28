package pt.ubi.di.pdm.modadebolsa.ui;

import java.text.Normalizer;
import java.util.Locale;

public final class TextoUtil {

    private TextoUtil() { }

    /** Minúsculas e sem acentos: "Lã" -> "la". Usado nas pesquisas por nome. */
    public static String normalizar(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s.trim(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT);
    }
}
