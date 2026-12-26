package cn.gitstars.app.ui.chat;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.PersistableBundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.R;
import cn.gitstars.app.data.chat.ChatRepository;
import cn.gitstars.app.data.chat.ChatStreamReducer.Answer;
import cn.gitstars.app.data.chat.ChatStreamReducer.Phase;
import cn.gitstars.app.data.chat.ChatStreamReducer.Repo;
import cn.gitstars.app.data.detail.SafeLinks;
import cn.gitstars.app.databinding.ItemChatRepoBinding;
import cn.gitstars.app.databinding.ItemChatTurnBinding;
import cn.gitstars.app.ui.widget.UiStyle;

import static cn.gitstars.app.ui.Views.show;

/** Reverse layout keeps the end of a multi-screen answer reachable at offset zero. */
final class ChatAdapter extends RecyclerView.Adapter<ChatAdapter.Holder> {
    private final Runnable retry;
    private final Consumer<Repo> open;
    private final Consumer<String> compare;
    private String resolving = "";
    private List<ChatRepository.Turn> turns = Collections.emptyList();

    ChatAdapter(Runnable retry, Consumer<Repo> open, Consumer<String> compare) {
        this.retry = retry;
        this.open = open;
        this.compare = compare;
    }

    void updateBasket(String pending) {
        resolving = pending;
        notifyItemRangeChanged(0, turns.size(), "basket");
    }

    void submit(List<ChatRepository.Turn> next) {
        if (turns == next) return;
        int old = turns.size();
        turns = next;
        if (next.size() > old) {
            notifyItemRangeInserted(0, next.size() - old);
            if (old > 0) notifyItemChanged(next.size() - old);
        } else if (next.size() < old) {
            notifyItemRangeRemoved(0, old - next.size());
        } else if (old > 0) notifyItemChanged(0);
    }

    @Override public int getItemCount() { return turns.size(); }

    @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
        return new Holder(ItemChatTurnBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override public void onBindViewHolder(@NonNull Holder holder, int position, @NonNull List<Object> payloads) {
        if (payloads.isEmpty()) onBindViewHolder(holder, position);
        else holder.bindBasket(resolving);
    }

    @Override public void onBindViewHolder(@NonNull Holder holder, int position) {
        var turn = turns.get(turns.size() - position - 1);
        var b = holder.binding;
        Context context = b.getRoot().getContext();
        Answer a = turn.answer();
        show(b.chatSteps, position == 0 && (a.phase().active() || a.phase() == Phase.DONE));
        b.chatSteps.showStep(a.phase() == Phase.DONE ? 4 : switch (a.step()) {
            case UNDERSTAND -> 1;
            case RETRIEVE -> 2;
            case ANSWER -> 3;
        });
        b.userText.setText(turn.question());
        b.answer.setText(a.text().isEmpty() && a.phase() == Phase.DONE
                ? context.getString(R.string.chat_empty) : a.text());
        holder.evidence(a.repos(), open, compare);
        holder.bindBasket(resolving);
        b.progress.setTextColor(context.getColor(a.error() == null ? R.color.gs_muted : R.color.gs_err));
        String status = switch (a.phase()) {
            case CONNECTING, RECEIVING -> a.progress();
            case DONE -> a.tookMs() < 0 ? context.getString(R.string.chat_complete)
                    : context.getString(R.string.chat_duration, a.tookMs());
            case CANCELLED -> context.getString(R.string.chat_cancelled);
            case INTERRUPTED -> context.getString(R.string.chat_interrupted);
            case FAILED -> context.getString(R.string.chat_failed);
        };
        if (a.error() != null) status += "\n" + a.error().getMessage();
        if (!status.contentEquals(b.progress.getText())) b.progress.setText(status);
        String ref = a.error() != null && !a.error().reference.isEmpty() ? a.error().reference : a.requestId();
        show(b.reference, a.error() != null && !ref.isEmpty());
        b.reference.setText(context.getString(R.string.chat_reference, ref));
        show(b.copyAnswer, !a.text().isEmpty() && !a.phase().active());
        b.copyAnswer.setOnClickListener(v -> copy(context, a.text()));
        show(b.retryTurn, position == 0 && !a.phase().active() && a.phase() != Phase.DONE);
        b.retryTurn.setOnClickListener(v -> retry.run());
    }

    private static void copy(Context context, String text) {
        ClipData clip = ClipData.newPlainText(context.getString(R.string.chat_title), text);
        if (Build.VERSION.SDK_INT >= 33) {
            PersistableBundle extras = new PersistableBundle();
            extras.putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true);
            clip.getDescription().setExtras(extras);
        }
        context.getSystemService(ClipboardManager.class).setPrimaryClip(clip);
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, R.string.chat_copied, Toast.LENGTH_SHORT).show();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final ItemChatTurnBinding binding;
        private List<Repo> cards = Collections.emptyList();

        Holder(ItemChatTurnBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bindBasket(String resolving) {
            var basket = GitStarsApp.from(itemView.getContext()).accounts().basket();
            for (int i = 0; i < cards.size(); i++) {
                Repo repo = cards.get(i);
                if (repo.external() || !SafeLinks.validName(repo.fullName())) continue;
                Button button = binding.evidence.getChildAt(i).findViewById(R.id.chatCompare);
                boolean added = basket.contains(repo.fullName());
                button.setEnabled(!added && resolving.isEmpty());
                String label = itemView.getContext().getString(added ? R.string.compare_added
                        : resolving.equals(repo.fullName()) ? R.string.chat_lookup : R.string.compare_add);
                if (label.contentEquals(button.getText())) continue;
                button.setText(label);
                button.setContentDescription(itemView.getContext().getString(
                        R.string.compare_action, repo.fullName(), button.getText()));
            }
        }

        void evidence(List<Repo> items, Consumer<Repo> open, Consumer<String> compare) {
            if (cards.equals(items)) return;
            cards = items;
            show(binding.citations, !items.isEmpty());
            binding.evidence.removeAllViews();
            Context context = itemView.getContext();
            for (Repo repo : cards) {
                var card = ItemChatRepoBinding.inflate(LayoutInflater.from(context), binding.evidence, false);
                String name = repo.fullName();
                card.chatAvatar.setText(UiStyle.monogram(name));
                int tint = UiStyle.avatarBackground(context, name);
                int ink = UiStyle.avatarForeground(context, name);
                card.chatAvatar.setBackgroundTintList(ColorStateList.valueOf(tint));
                card.chatAvatar.setTextColor(ink);
                card.chatLanguage.setBackgroundTintList(ColorStateList.valueOf(tint));
                card.chatLanguage.setTextColor(ink);
                card.chatLanguage.setText(repo.language());
                show(card.chatLanguage, !repo.language().isEmpty());
                UiStyle.tabular(card.chatStars);
                show(card.chatStars, repo.stars() != null);
                if (repo.stars() != null) card.chatStars.setText(context.getString(R.string.star_number,
                        java.text.NumberFormat.getIntegerInstance().format(repo.stars())));
                card.repo.setText(repo.external() ? context.getString(R.string.chat_external, name) : name);
                card.chatDescription.setText(repo.displayDescription());
                show(card.chatDescription, card.chatDescription.length() > 0);
                boolean indexed = !repo.external() && SafeLinks.validName(name);
                show(card.chatCompare, indexed);
                show(card.chatDetails, indexed);
                if (indexed) {
                    card.chatCompare.setOnClickListener(v -> compare.accept(name));
                    card.chatDetails.setContentDescription(context.getString(R.string.match_detail, name));
                    card.chatDetails.setOnClickListener(v -> open.accept(repo));
                }
                binding.evidence.addView(card.getRoot());
            }
        }
    }
}
