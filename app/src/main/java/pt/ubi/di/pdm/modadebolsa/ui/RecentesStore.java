package pt.ubi.di.pdm.modadebolsa.ui;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * Guarda os ids dos últimos moldes/tecidos abertos (o mais recente primeiro)
 * para o dashboard. Usa SharedPreferences, tal como as paletas.
 */
public final class RecentesStore {

    public static final String MOLDES = "moldes";
    public static final String TECIDOS = "tecidos";

    private static final String PREFS = "ModaDeBolsa_Recentes";
    private static final int MAXIMO = 6;

    private RecentesStore() { }

    public static void registar(Context ctx, String tipo, int id) {
        List<Integer> ids = obter(ctx, tipo);
        ids.remove(Integer.valueOf(id));
        ids.add(0, id);
        while (ids.size() > MAXIMO) ids.remove(ids.size() - 1);

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(ids.get(i));
        }
        prefs(ctx).edit().putString(tipo, sb.toString()).apply();
    }

    public static List<Integer> obter(Context ctx, String tipo) {
        List<Integer> ids = new ArrayList<>();
        String guardado = prefs(ctx).getString(tipo, "");
        if (guardado.isEmpty()) return ids;
        for (String s : guardado.split(",")) {
            try {
                ids.add(Integer.parseInt(s.trim()));
            } catch (NumberFormatException ignorar) { }
        }
        return ids;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
