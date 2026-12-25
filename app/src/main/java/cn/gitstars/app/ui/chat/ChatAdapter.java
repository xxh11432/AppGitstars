package cn.gitstars.app.ui.chat;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.os.PersistableBundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import cn.gitstars.app.R;
import cn.gitstars.app.data.chat.ChatRepository;
import cn.gitstars.app.data.chat.ChatStreamReducer.Answer;
import cn.gitstars.app.data.chat.ChatStreamReducer.Phase;
import cn.gitstars.app.data.chat.ChatStreamReducer.Repo;
import cn.gitstars.app.databinding.ItemChatRepoBinding;
import cn.gitstars.app.databinding.ItemChatTurnBinding;

import static cn.gitstars.app.ui.Views.show;

/** Reverse layout keeps the end of a multi-screen answer reachable at offset zero. */
final class ChatAdapter extends RecyclerView.Adapter<ChatAdapter.Holder> {
    private final Runnable retry;
    private final Consumer<Repo> open;
    private List<ChatRepository.Turn> turns = Collections.emptyList();

    ChatAdapter(Runnable retry, Consumer<Repo> open) {
        this.retry = retry;
        this.open = open;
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

    @Override public void onBindViewHolder(@NonNull Holder holder, int position) {
        var turn = turns.get(turns.size() - position - 1);
        var b = holder.binding;
        Context context = b.getRoot().getContext();
        Answer a = turn.answer();
        b.userText.setText(turn.question());
        b.answer.setText(a.text().isEmpty() && a.phase() == Phase.DONE
                ? context.getString(R.string.chat_empty) : a.text());
        holder.evidence(a.repos(), open);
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

        void evidence(List<Repo> items, Consumer<Repo> open) {
            if (cards.equals(items)) return;
            cards = items;
            binding.evidence.removeAllViews();
            Context context = itemView.getContext();
            for (Repo repo : cards) {
                TextView card = ItemChatRepoBinding.inflate(LayoutInflater.from(context), binding.evidence, false).getRoot();
                String label = repo.external() ? context.getString(R.string.chat_external, repo.fullName()) : repo.fullName();
                if (!repo.description().isEmpty()) label += "\n" + repo.description();
                card.setText(label);
                card.setOnClickListener(v -> open.accept(repo));
                binding.evidence.addView(card);
            }
        }
    }
}
