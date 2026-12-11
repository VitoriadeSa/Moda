package pt.ubi.di.pdm.modadebolsa.ui;

import android.view.LayoutInflater;
import android.widget.ImageView;
import android.view.ViewGroup;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import pt.ubi.di.pdm.modadebolsa.databinding.ItemRecenteBinding;

/** Lista horizontal de moldes ou tecidos recentes no dashboard. */
public class RecenteAdapter extends RecyclerView.Adapter<RecenteAdapter.VH> {

    public static class Item {
        public final int id;
        public final String nome;
        public final String pathImagem;
        @DrawableRes public final int placeholder;

        public Item(int id, String nome, String pathImagem, @DrawableRes int placeholder) {
            this.id = id;
            this.nome = nome;
            this.pathImagem = pathImagem;
            this.placeholder = placeholder;
        }
    }

    public interface OnItemClick { void onClick(Item item); }

    private List<Item> itens = new ArrayList<>();
    private final OnItemClick listener;
    /** true para fotografias de tecidos (preenchem o cartão); false para silhuetas de moldes. */
    private final boolean preencher;

    public RecenteAdapter(boolean preencher, OnItemClick listener) {
        this.preencher = preencher;
        this.listener = listener;
    }

    static class VH extends RecyclerView.ViewHolder {
        final ItemRecenteBinding b;

        VH(ItemRecenteBinding b) {
            super(b.getRoot());
            this.b = b;
        }
    }

    @NonNull @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH(ItemRecenteBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        Item item = itens.get(position);
        holder.b.tvNomeRecente.setText(item.nome);
        boolean foto = preencher || ImagemUtil.temImagem(holder.itemView.getContext(), item.pathImagem);
        float d = holder.itemView.getResources().getDisplayMetrics().density;

        holder.b.ivRecente.setScaleType(foto ? ImageView.ScaleType.CENTER_CROP
                : ImageView.ScaleType.FIT_CENTER);
        int padding = foto ? 0 : (int) (8 * d);
        holder.b.ivRecente.setPadding(padding, padding, padding, padding);

        ImagemUtil.carregar(holder.b.ivRecente, item.pathImagem, item.placeholder);
        holder.itemView.setOnClickListener(v -> listener.onClick(item));
    }

    @Override
    public int getItemCount() { return itens.size(); }

    public void definir(List<Item> novos) {
        itens = novos == null ? new ArrayList<>() : new ArrayList<>(novos);
        notifyDataSetChanged();
    }
}
