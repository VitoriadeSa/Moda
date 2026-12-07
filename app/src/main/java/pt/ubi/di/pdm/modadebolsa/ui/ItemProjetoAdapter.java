
package pt.ubi.di.pdm.modadebolsa.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import pt.ubi.di.pdm.modadebolsa.databinding.ItemRecenteBinding;

public class ItemProjetoAdapter extends RecyclerView.Adapter<ItemProjetoAdapter.VH> {

    public interface OnItemLongClick { void onLongClick(Item item); }
    private OnItemLongClick longClickListener;


    public static class Item {
        public final int id;
        public final String nome;
        public final String pathImagem;
        public final int placeholder;

        public Item(int id, String nome, String pathImagem, int placeholder) {
            this.id = id;
            this.nome = nome;
            this.pathImagem = pathImagem;
            this.placeholder = placeholder;
        }
    }

    public interface OnItemClick {
        void onClick(Item item);
    }

    private List<Item> itens = new ArrayList<>();
    private final OnItemClick listener;
    private final boolean preencher;

    public ItemProjetoAdapter(boolean preencher, OnItemClick listener) {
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

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH(ItemRecenteBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        Item item = itens.get(position);

        holder.b.tvNomeRecente.setText(item.nome);

        boolean foto = preencher || ImagemUtil.temImagem(holder.itemView.getContext(), item.pathImagem);
        holder.b.ivRecente.setScaleType(
                foto ? ImageView.ScaleType.CENTER_CROP
                        : ImageView.ScaleType.FIT_CENTER);

        int padding = foto ? 0 : (int) (8 *
                                             holder.itemView.getResources().getDisplayMetrics().density);

        holder.b.ivRecente.setPadding(padding, padding, padding, padding);

        ImagemUtil.carregar(
                holder.b.ivRecente,
                item.pathImagem,
                item.placeholder
        );

        holder.itemView.setOnClickListener(v -> listener.onClick(item));

        holder.itemView.setOnLongClickListener(v -> {
            if (longClickListener == null) return false;
            longClickListener.onLongClick(item);
            return true;
        });
    }

    @Override
    public int getItemCount() {
        return itens.size();
    }

    public void definir(List<Item> novos) {
        itens = novos == null ? new ArrayList<>() : new ArrayList<>(novos);
        notifyDataSetChanged();
    }

    public void setOnItemLongClick(OnItemLongClick listener) {
        this.longClickListener = listener;
    }

    public static void confirmar(Context context, String titulo, String mensagem,
                                 Runnable aoConfirmar) {
        confirmar(context, titulo, mensagem, "Eliminar", aoConfirmar);
    }

    public static void confirmar(Context context, String titulo, String mensagem,
                                 String textoBotao, Runnable aoConfirmar) {
        new AlertDialog.Builder(context)
                .setTitle(titulo)
                .setMessage(mensagem)
                .setPositiveButton(textoBotao, (dialog, which) -> aoConfirmar.run())
                .setNegativeButton("Cancelar", null)
                .show();
    }
}
