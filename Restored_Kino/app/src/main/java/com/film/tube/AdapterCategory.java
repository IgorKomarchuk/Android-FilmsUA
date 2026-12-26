package com.film.tube;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.film.tube.models.Category;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class AdapterCategory extends RecyclerView.Adapter<AdapterCategory.Holder> {
    interface OnItemClickListener { void onItemClick(Category category); }
    private final List<Category> items = new ArrayList<>();
    private final OnItemClickListener listener;
    private String selected = "0";

    AdapterCategory(OnItemClickListener listener) {
        this.listener = listener;
    }

    void submit(List<Category> categories) {
        AdapterRows.replace(this, items, categories,
                (before, after) -> Objects.equals(before.getCid(), after.getCid()),
                (before, after) -> Objects.equals(before.getDisplayName(), after.getDisplayName()));
    }

    void select(String key) {
        String previous = selected;
        selected = key == null ? "0" : key;
        if (previous.equals(selected)) return;
        for (int i = 0; i < items.size(); i++) {
            String id = items.get(i).getCid();
            if (previous.equals(id) || selected.equals(id)) notifyItemChanged(i);
        }
    }

    @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
        return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_category, parent, false));
    }
    @Override public void onBindViewHolder(@NonNull Holder holder, int position) {
        Category category = items.get(position);
        holder.label.setText(category.getDisplayName());
        holder.itemView.setSelected(selected.equals(category.getCid()));
        holder.itemView.setOnClickListener(v -> listener.onItemClick(category));
    }
    @Override public int getItemCount() { return items.size(); }
    static class Holder extends RecyclerView.ViewHolder {
        final TextView label;
        Holder(View view) { super(view); label = view.findViewById(R.id.category_title); }
    }
}
