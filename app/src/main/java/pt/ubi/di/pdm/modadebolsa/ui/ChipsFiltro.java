package pt.ubi.di.pdm.modadebolsa.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.StringRes;
import androidx.core.content.ContextCompat;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import pt.ubi.di.pdm.modadebolsa.R;

/** Constrói os grupos de chips dos painéis de filtros (tecidos e moldes). */
public final class ChipsFiltro {

    private ChipsFiltro() { }

    /** Acrescenta ao contentor um rótulo + um grupo de chips de seleção única (opcional). */
    public static ChipGroup adicionarGrupo(Context ctx, LinearLayout contentor,
                                           @StringRes int rotuloRes, String[] opcoes) {
        TextView rotulo = new TextView(ctx);
        rotulo.setText(rotuloRes);
        rotulo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        rotulo.setTypeface(rotulo.getTypeface(), Typeface.BOLD);
        rotulo.setTextColor(ContextCompat.getColor(ctx, R.color.texto_primario));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(ctx, 12);
        contentor.addView(rotulo, lp);

        ChipGroup grupo = new ChipGroup(ctx);
        grupo.setSingleSelection(true);
        grupo.setSelectionRequired(false);   // tocar outra vez no chip desmarca-o
        grupo.setChipSpacingHorizontal(dp(ctx, 8));
        for (String opcao : opcoes) {
            Chip chip = (Chip) LayoutInflater.from(ctx)
                    .inflate(R.layout.item_chip_filtro, grupo, false);
            chip.setText(opcao);
            grupo.addView(chip);
        }
        contentor.addView(grupo, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return grupo;
    }

    /** Texto do chip selecionado, ou null se nenhum. */
    public static String selecionado(ChipGroup grupo) {
        int id = grupo.getCheckedChipId();
        if (id == View.NO_ID) return null;
        Chip chip = grupo.findViewById(id);
        return chip == null ? null : chip.getText().toString();
    }

    public static int dp(Context ctx, float valor) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, valor, ctx.getResources().getDisplayMetrics());
    }
}
