package com.film.tube;

import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.button.MaterialButton;

/** Pages are fetched on a deliberate tap, never by scrolling or binding a view. */
final class PagingFooter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    interface Request { void next(); }
    private final Request request;
    private boolean visible;

    PagingFooter(Request request) { this.request = request; }

    void visible(boolean show) {
        if (show == visible) return;
        visible = show;
        if (visible) notifyItemInserted(0);
        else notifyItemRemoved(0);
    }

    @Override public int getItemCount() { return visible ? 1 : 0; }

    @NonNull @Override public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
        MaterialButton more = new MaterialButton(parent.getContext());
        RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        int margin = parent.getResources().getDimensionPixelSize(R.dimen.film_gutter);
        params.setMargins(margin, 0, margin, margin);
        more.setLayoutParams(params);
        more.setMinHeight(Math.round(parent.getResources().getDisplayMetrics().density * 52));
        more.setText(R.string.catalog_more);
        more.setOnClickListener(v -> { if (visible) request.next(); });
        return new RecyclerView.ViewHolder(more) {};
    }

    @Override public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {}
}
