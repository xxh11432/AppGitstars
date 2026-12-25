package cn.gitstars.app.ui.discover;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import cn.gitstars.app.R;
import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.databinding.ItemRepoCardBinding;
import cn.gitstars.app.ui.Views;

import static cn.gitstars.app.network.Json.or;

/** Set numbered=false to reuse the cards outside a ranking. Selection stays with the caller. */
public final class RepoCardAdapter extends ListAdapter<RepoCardAdapter.Card, RepoCardAdapter.Holder> {
    record Card(Repo repo, int rank) {}

    private final boolean numbered;
    private final Consumer<Repo> onClick;

    public RepoCardAdapter(boolean numbered, Consumer<Repo> onClick) {
        super(new DiffUtil.ItemCallback<>() {
            @Override public boolean areItemsTheSame(@NonNull Card old, @NonNull Card next) {
                return old.repo.fullName().equals(next.repo.fullName());
            }

            @Override public boolean areContentsTheSame(@NonNull Card old, @NonNull Card next) {
                return old.equals(next);
            }
        });
        this.numbered = numbered;
        this.onClick = onClick;
    }

    public void submitRepos(List<Repo> repos) {
        List<Card> cards = new ArrayList<>(repos.size());
        for (Repo repo : repos) cards.add(new Card(repo, numbered ? cards.size() + 1 : 0));
        submitList(cards);
    }

    @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Holder(ItemRepoCardBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override public void onBindViewHolder(@NonNull Holder holder, int position) {
        Card card = getItem(position);
        Repo repo = card.repo;
        ItemRepoCardBinding row = holder.binding;
        Context context = row.getRoot().getContext();
        String missing = context.getString(R.string.repo_missing);
        NumberFormat numbers = NumberFormat.getIntegerInstance();
        String stars = repo.stars() == null ? missing : numbers.format(repo.stars());
        Views.show(row.position, numbered);
        row.position.setText(numbers.format(card.rank));
        row.fullName.setText(repo.fullName());
        row.summary.setText(or(repo.summary(), context.getString(R.string.repo_no_summary)));
        row.stats.setText(context.getString(R.string.repo_stars_language, stars,
                or(repo.language(), context.getString(R.string.repo_no_language))));
        row.platforms.setText(context.getString(R.string.repo_platform,
                or(String.join("、", repo.displayPlatforms()), missing)));
        row.pushed.setText(context.getString(R.string.repo_pushed, or(repo.pushedAt().replace('T', ' '), missing)));
        String prefix = numbered ? context.getString(R.string.repo_rank, card.rank) + "，" : "";
        row.getRoot().setContentDescription(prefix + repo.fullName() + "，" + row.summary.getText()
                + "，" + row.stats.getText() + "，" + row.platforms.getText() + "，" + row.pushed.getText());
        row.getRoot().setOnClickListener(view -> onClick.accept(repo));
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final ItemRepoCardBinding binding;
        Holder(ItemRepoCardBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
