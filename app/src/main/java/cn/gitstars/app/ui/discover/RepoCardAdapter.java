package cn.gitstars.app.ui.discover;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.lifecycle.LifecycleOwner;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.R;
import cn.gitstars.app.data.favorites.Favorites;
import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.databinding.ItemRepoCardBinding;
import cn.gitstars.app.ui.FavoriteActions;
import cn.gitstars.app.ui.Views;
import cn.gitstars.app.ui.widget.UiStyle;

import static cn.gitstars.app.network.Json.or;

/** Set numbered=false to reuse the cards outside a ranking. Selection stays with the caller. */
public final class RepoCardAdapter extends ListAdapter<RepoCardAdapter.Card, RepoCardAdapter.Holder> {
    record Card(Repo repo, int rank) {}

    private final boolean numbered;
    private final Consumer<Repo> onClick;
    private FavoriteActions actions;
    private Favorites favorites;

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

    public void bindFavorites(Context context, LifecycleOwner owner) {
        var accounts = GitStarsApp.from(context).accounts();
        favorites = accounts.favorites();
        accounts.basketChanges().observe(owner, names -> notifyItemRangeChanged(0, getItemCount(), names));
        actions = new FavoriteActions(accounts, owner);
        accounts.changes().observe(owner, state -> {
            if (state.signedIn()) checkCards(getCurrentList());
            else notifyItemRangeChanged(0, getItemCount(), state.generation());
        });
        accounts.favoriteChanges().observe(owner, value -> notifyItemRangeChanged(0, getItemCount(), value.generation()));
    }

    @Override public void onCurrentListChanged(@NonNull List<Card> previous, @NonNull List<Card> current) {
        super.onCurrentListChanged(previous, current);
        if (favorites != null) {
            List<Card> added = new ArrayList<>(current);
            added.removeAll(new HashSet<>(previous));
            checkCards(added);
        }
    }

    private void checkCards(List<Card> cards) {
        List<String> names = new ArrayList<>();
        for (Card card : cards) names.add(card.repo.fullName());
        favorites.checkCards(names);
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
        NumberFormat numbers = NumberFormat.getIntegerInstance();
        int radius = context.getResources().getDimensionPixelSize(R.dimen.gs_radius_sm);
        boolean top = numbered && card.rank <= 3;
        Views.show(row.position, numbered);
        String positionLabel = numbers.format(card.rank);
        row.position.setText(top ? context.getString(R.string.star_number, positionLabel) : positionLabel);
        int badge = switch (card.rank) {
            case 1 -> R.color.gs_gold_bright;
            case 2 -> R.color.gs_slate_bg;
            case 3 -> R.color.gs_clay_bg;
            default -> R.color.gs_subtle;
        };
        int ink = switch (card.rank) {
            case 1 -> R.color.gs_on_gold_bright;
            case 2 -> R.color.gs_slate_fg;
            case 3 -> R.color.gs_clay_fg;
            default -> R.color.gs_sub;
        };
        row.position.setBackground(RepoPresentation.rounded(context.getColor(badge), radius));
        row.position.setTextColor(context.getColor(ink));
        String key = repo.fullName();
        row.monogram.setText(UiStyle.monogram(key));
        row.monogram.setBackground(RepoPresentation.rounded(UiStyle.avatarBackground(context, key), radius));
        row.monogram.setTextColor(UiStyle.avatarForeground(context, key));
        row.fullName.setText(RepoPresentation.name(repo));
        String owner = RepoPresentation.owner(repo);
        String date = repo.pushedAt().split("[T ]", 2)[0];
        row.pushed.setText(date.isEmpty() ? owner : context.getString(R.string.discover_subtitle, owner, date));
        row.summary.setText(or(repo.summary(), context.getString(R.string.repo_no_summary)));
        String language = or(repo.language(), context.getString(R.string.repo_no_language));
        row.language.setText(language);
        row.platforms.setText(String.join("、", repo.displayPlatforms()));
        Views.show(row.platforms, row.platforms.length() != 0);
        boolean unknown = switch (repo.license().trim().toUpperCase(Locale.ROOT)) {
            case "", "UNKNOWN", "NOASSERTION", "NONE", "N/A", "NULL", "OTHER", "未知", "-", "—" -> true;
            default -> false;
        };
        row.license.setText(unknown ? context.getString(R.string.discover_license_unknown) : repo.license());
        row.license.setBackgroundResource(unknown ? R.drawable.bg_pill_gold : R.drawable.bg_pill_neutral);
        row.license.setTextColor(context.getColor(unknown ? R.color.gs_gold_text : R.color.gs_sub));
        // Rank snapshots contain a single total, never a series or a period delta.
        row.stats.setText(RepoPresentation.stars(repo.stars()));
        String signals = signals(context, row, repo);
        String forks = repo.forks() == null ? "" : context.getString(R.string.card_forks,
                RepoPresentation.stars(repo.forks()));
        label(row.forks, forks);
        Views.show(row.trend, false);
        label(row.velocity, repo.velocityScore() == null ? "" : context.getString(R.string.card_velocity, repo.velocityScore()));
        row.metricLanguage.setText(language);
        row.languageDot.setBackground(RepoPresentation.rounded(languageColor(context, language), radius));
        String stars = repo.stars() == null ? context.getString(R.string.repo_missing) : numbers.format(repo.stars());
        String prefix = numbered ? context.getString(R.string.repo_rank, card.rank) + "，" : "";
        row.getRoot().setContentDescription(prefix + key + "，" + row.summary.getText()
                + "，" + context.getString(R.string.repo_stars_language, stars, language)
                + "，" + row.platforms.getText() + "，" + row.license.getText() + "，" + row.pushed.getText()
                + "，" + signals + "，" + forks + "，" + row.velocity.getText());
        row.getRoot().setOnClickListener(view -> onClick.accept(repo));
        if (actions != null) {
            actions.render(row.actions, key, FavoriteActions.Place.CARD);
            // Preserve the shared listener, confirmation dialog, icon and spoken action label.
            MaterialButton bookmark = row.actions.toggleFavorite;
            bookmark.setTooltipText(bookmark.getText());
            bookmark.setText(null);
            CharSequence error = row.actions.favoriteError.getText();
            Views.show(row.actions.favoriteError, false);
            row.cardFavoriteError.setText(error);
            Views.show(row.cardFavoriteError, error.length() > 0);
        }
        RepoPresentation.bindCompare(row.cardCompare, repo, false);
    }

    private static String signals(Context context, ItemRepoCardBinding row, Repo repo) {
        String focus = RepoPresentation.skillKind(context, repo.skillKind());
        if (focus.isEmpty()) focus = switch (repo.difficulty()) {
            case "beginner" -> context.getString(R.string.card_beginner);
            case "intermediate" -> context.getString(R.string.card_intermediate);
            case "advanced" -> context.getString(R.string.card_advanced);
            default -> repo.difficulty();
        };
        boolean compose = Boolean.TRUE.equals(repo.hasDockerCompose()) || repo.localSignals() != null
                && Boolean.TRUE.equals(repo.localSignals().hasDockerCompose());
        String deploy = compose || repo.deployMode().equals("docker-compose") ? "Docker Compose" : repo.deployMode();
        String learn = repo.learnScore() == null ? "" : context.getString(R.string.card_learn, repo.learnScore());
        label(row.focus, focus);
        label(row.deploy, deploy);
        label(row.learn, learn);
        String summary = String.join(" ", focus, deploy, learn).trim();
        Views.show(row.signals, !summary.isEmpty());
        return summary;
    }

    private static void label(TextView view, String text) {
        view.setText(text);
        Views.show(view, !text.isEmpty());
    }

    private static int languageColor(Context context, String language) {
        return switch (language.toLowerCase(Locale.ROOT)) {
            case "java" -> 0xFFB07219;
            case "kotlin" -> context.getColor(R.color.gs_clay_fg);
            case "typescript" -> 0xFF3178C6;
            case "javascript" -> 0xFFF1E05A;
            case "python" -> 0xFF3572A5;
            case "go" -> 0xFF00ADD8;
            case "rust" -> 0xFFDEA584;
            case "swift" -> 0xFFF05138;
            case "c++" -> 0xFFF34B7D;
            case "dart" -> 0xFF00B4AB;
            default -> context.getColor(R.color.gs_muted);
        };
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final ItemRepoCardBinding binding;
        Holder(ItemRepoCardBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            UiStyle.tabular(binding.stats);
            UiStyle.tabular(binding.position);
            GradientDrawable background = (GradientDrawable) binding.metrics.getBackground().mutate();
            background.setCornerRadius(itemView.getResources().getDimensionPixelSize(R.dimen.gs_radius_sm));
            MaterialButton bookmark = binding.actions.toggleFavorite;
            bookmark.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
            bookmark.setIconPadding(0);
            bookmark.setPaddingRelative(0, 0, 0, 0);
            bookmark.getLayoutParams().width = ViewGroup.LayoutParams.MATCH_PARENT;
        }
    }
}
