package pt.ubi.di.pdm.modadebolsa.ui;

import android.app.Activity;
import android.content.Intent;

import com.google.android.material.bottomnavigation.BottomNavigationView;

import pt.ubi.di.pdm.modadebolsa.CategoriasActivity;
import pt.ubi.di.pdm.modadebolsa.CirculoCoresActivity;
import pt.ubi.di.pdm.modadebolsa.ColaboracaoActivity;
import pt.ubi.di.pdm.modadebolsa.ListaTecidosActivity;
import pt.ubi.di.pdm.modadebolsa.MainActivity;
import pt.ubi.di.pdm.modadebolsa.R;

public final class NavegacaoInferior {

    private NavegacaoInferior() {
    }

    // "selecionado" é o id do separador desta página (0 = nenhum, como no dashboard)
    public static void configurar(Activity activity, BottomNavigationView nav, int selecionado) {
        nav.setSelectedItemId(selecionado);

        // Os dois listeners fazem o mesmo: no dashboard (selecionado = 0), o primeiro
        // separador pode já aparecer marcado, e tocar nele cai no "reselected".
        nav.setOnItemSelectedListener(item -> {
            navegar(activity, item.getItemId(), selecionado);
            return true;
        });
        nav.setOnItemReselectedListener(item ->
                navegar(activity, item.getItemId(), selecionado));
    }

    private static void navegar(Activity activity, int id, int selecionado) {
        if (id == selecionado) {
            return; // já estamos nesta página
        }

        Class<?> destino;
        if (id == R.id.nav_moldes)       destino = CategoriasActivity.class;
        else if (id == R.id.nav_tecidos) destino = ListaTecidosActivity.class;
        else if (id == R.id.nav_cores)   destino = CirculoCoresActivity.class;
        else                             destino = ColaboracaoActivity.class;

        abrir(activity, destino);
    }

    // Para o logo: volta ao dashboard
    public static void irParaInicio(Activity activity) {
        abrir(activity, MainActivity.class);
        activity.finish();
    }

    private static void abrir(Activity activity, Class<?> destino) {
        Intent i = new Intent(activity, destino);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        activity.startActivity(i);
        activity.overridePendingTransition(0, 0);
    }
}