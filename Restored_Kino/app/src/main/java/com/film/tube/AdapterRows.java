package com.film.tube;

import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.film.tube.models.Video;
import java.util.List;
import java.util.function.BiPredicate;

/** Main-thread updates for adapter-owned lists. Callers may reuse their page buffers. */
final class AdapterRows {
    private AdapterRows() {}

    static boolean sameMovie(Object before, Object after) {
        if (before == after) return true;
        if (!(before instanceof Video) || !(after instanceof Video)) return false;
        String id = ((Video) before).vid;
        return id != null && id.equals(((Video) after).vid);
    }

    static <T> void replace(RecyclerView.Adapter<?> adapter, List<T> items, List<T> next,
                            BiPredicate<T, T> sameItem, BiPredicate<T, T> sameContent) {
        DiffUtil.DiffResult changes = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override public int getOldListSize() { return items.size(); }
            @Override public int getNewListSize() { return next.size(); }
            @Override public boolean areItemsTheSame(int oldIndex, int newIndex) {
                return sameItem.test(items.get(oldIndex), next.get(newIndex));
            }
            @Override public boolean areContentsTheSame(int oldIndex, int newIndex) {
                return sameContent.test(items.get(oldIndex), next.get(newIndex));
            }
        }, false);
        items.clear();
        items.addAll(next);
        changes.dispatchUpdatesTo(adapter);
    }
}
