package cn.gitstars.app.ui.chat;

import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import cn.gitstars.app.R;
import cn.gitstars.app.data.chat.ChatRepository;
import cn.gitstars.app.databinding.FragmentChatBinding;
import cn.gitstars.app.databinding.ItemChatRetryBinding;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.ui.Views;
import cn.gitstars.app.ui.detail.RepoDetailActivity;
import cn.gitstars.app.ui.login.LoginActivity;
import cn.gitstars.app.ui.match.MatchActivity;

import static cn.gitstars.app.ui.Views.show;

public final class ChatFragment extends Fragment {
    private FragmentChatBinding b;
    private ChatViewModel vm;
    private LinearLayoutManager layout;
    private ChatAdapter adapter;
    private AlertDialog confirmation;
    private long generation = -1;
    private boolean follow = true;

    public ChatFragment() { super(R.layout.fragment_chat); }

    @Override public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        b = FragmentChatBinding.bind(view);
        view.setSaveFromParentEnabled(false);
        var owner = NavHostFragment.findNavController(this).getBackStackEntry(R.id.assistant);
        vm = new ViewModelProvider(owner).get(ChatViewModel.class);
        layout = new LinearLayoutManager(requireContext(), RecyclerView.VERTICAL, true);
        layout.setStackFromEnd(true);
        b.messages.setLayoutManager(layout);
        b.messages.setItemAnimator(null);
        b.messages.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(@NonNull RecyclerView list, int dx, int dy) {
                if (list.getScrollState() != RecyclerView.SCROLL_STATE_IDLE && dy < 0) follow = false;
                if (!list.canScrollVertically(1)) follow = true;
                show(b.latest, !follow);
            }
        });
        b.latest.setOnClickListener(v -> latest());
        b.chatLogin.setOnClickListener(v -> LoginActivity.open(v.getContext()));
        b.findProjects.setOnClickListener(v -> MatchActivity.open(requireContext()));
        Views.watch(b.question, value -> {
            vm.chat.edit(value);
            controls();
        });
        b.send.setOnClickListener(v -> {
            var current = vm.chat.state();
            if (current.busy()) vm.chat.stop();
            else if (current.retryable() && current.last().question().equals(vm.chat.draft())) retry();
            else {
                latest();
                vm.chat.send();
            }
        });
        vm.state.observe(getViewLifecycleOwner(), this::render);
        vm.quota.observe(getViewLifecycleOwner(), b.quota::setText);
        vm.accounts.changes().observe(getViewLifecycleOwner(), account -> {
            show(b.composer, account.signedIn());
            show(b.chatLogin, !account.signedIn());
            b.chatLogin.setEnabled(!account.restoring());
            b.intro.setText(account.signedIn() ? getString(R.string.chat_intro)
                    : Json.or(account.notice(), getString(account.restoring() ? R.string.restoring : R.string.chat_guest)));
        });
    }

    private void render(ChatRepository.State state) {
        if (adapter == null || state.generation() != generation) {
            if (confirmation != null) confirmation.dismiss();
            generation = state.generation();
            follow = true;
            long expected = generation;
            adapter = new ChatAdapter(this::retry, repo -> {
                if (expected != vm.accounts.state().generation()) return;
                if (repo == null || repo.external()) {
                    Toast.makeText(requireContext(), R.string.chat_repo_external, Toast.LENGTH_SHORT).show();
                } else {
                    RepoDetailActivity.open(requireContext(), repo.fullName());
                }
            });
            b.messages.setAdapter(adapter);
        }
        show(b.welcome, state.turns().isEmpty());
        show(b.messages, !state.turns().isEmpty());
        adapter.submit(state.turns());
        Views.text(b.question, vm.chat.draft());
        controls();
        if (follow) latest();
    }

    private void controls() {
        boolean busy = vm.chat.state().busy();
        String text = b.question.getText().toString();
        show(b.validation, text.codePointCount(0, text.length()) > 8000);
        b.send.setText(busy ? R.string.chat_stop : R.string.chat_send);
        b.send.setEnabled(busy || ChatRepository.valid(text));
    }

    private void latest() {
        follow = true;
        show(b.latest, false);
        if (adapter != null && adapter.getItemCount() > 0) layout.scrollToPositionWithOffset(0, 0);
    }

    private void retry() {
        var expected = vm.chat.state();
        if (!expected.retryable()) return;
        boolean known = expected.last().answer().conversationId() != null;
        if (vm.chat.userSaved()) {
            latest();
            vm.chat.retry(expected, true);
            return;
        }
        var options = ItemChatRetryBinding.inflate(getLayoutInflater());
        options.explanation.setText(known ? R.string.chat_known : R.string.chat_uncertain);
        options.resubmit.setText(known ? R.string.chat_resubmit : R.string.chat_retry);
        show(options.saved, known);
        confirmation = new MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.chat_confirm)
                .setView(options.getRoot()).setNegativeButton(R.string.chat_cancel, null).show();
        options.resubmit.setOnClickListener(v -> {
            confirmation.dismiss();
            latest();
            vm.chat.retry(expected, false);
        });
        options.saved.setOnClickListener(v -> {
            confirmation.dismiss();
            latest();
            vm.chat.retry(expected, true);
        });
    }

    @Override public void onDestroyView() {
        if (confirmation != null) confirmation.dismiss();
        confirmation = null;
        b.messages.setAdapter(null);
        adapter = null;
        layout = null;
        b = null;
        super.onDestroyView();
    }
}
