package pt.ubi.di.pdm.modadebolsa.ui;

import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import pt.ubi.di.pdm.modadebolsa.data.Molde;
import pt.ubi.di.pdm.modadebolsa.databinding.ItemMoldeBinding;

public class MoldeAdapter extends RecyclerView.Adapter<MoldeAdapter.VH> {

    public interface OnMoldeClick { void onClick(Molde molde); }

    /** Resultado atual da BD (já com o filtro de dificuldade aplicado). */
    private List<Molde> todos = new ArrayList<>();
    /** O que se vê: "todos" filtrado pelo texto da barra de pesquisa. */
    private List<Molde> visiveis = new ArrayList<>();
    private String consulta = "";
    private final OnMoldeClick listener;
    private final int placeholder;

    /** @param placeholder silhueta mostrada quando o molde não tem imagem */
    public MoldeAdapter(OnMoldeClick listener, @DrawableRes int placeholder) {
        this.listener = listener;
        this.placeholder = placeholder;
    }

    static class VH extends RecyclerView.ViewHolder {
        final ItemMoldeBinding b;

        VH(ItemMoldeBinding b) {
            super(b.getRoot());
            this.b = b;
        }
    }

    @NonNull @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH(ItemMoldeBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        Molde m = visiveis.get(position);
        holder.b.tvNomeMolde.setText(m.nomeMolde);

        boolean foto = ImagemUtil.temImagem(holder.itemView.getContext(), m.pathImagem);
        float d = holder.itemView.getResources().getDisplayMetrics().density;

        int padFoto = (int) (16 * d);     // padding quando há foto
        int padSilhueta = (int) (8 * d);  // padding da silhueta (placeholder)
        int pad = foto ? padFoto : padSilhueta;

        holder.b.ivMolde.setScaleType(foto ? ImageView.ScaleType.FIT_CENTER
                : ImageView.ScaleType.FIT_CENTER);
        holder.b.ivMolde.setPadding(pad, pad, pad, pad);
        ImagemUtil.carregar(holder.b.ivMolde, m.pathImagem, placeholder);
        holder.itemView.setOnClickListener(v -> listener.onClick(m));
    }

    @Override
    public int getItemCount() { return visiveis.size(); }

    public void definirLista(List<Molde> lista) {
        todos = lista == null ? new ArrayList<>() : new ArrayList<>(lista);
        aplicarConsulta();
    }

    /** Filtra por nome, ignorando maiúsculas e acentos. */
    public void filtrar(String texto) {
        consulta = TextoUtil.normalizar(texto);
        aplicarConsulta();
    }

    private void aplicarConsulta() {
        visiveis = new ArrayList<>();
        for (Molde m : todos) {
            if (consulta.isEmpty() || TextoUtil.normalizar(m.nomeMolde).contains(consulta)) {
                visiveis.add(m);
            }
        }
        notifyDataSetChanged();
    }
}
