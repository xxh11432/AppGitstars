package cn.gitstars.app.ui.login;

import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.R;
import cn.gitstars.app.databinding.FragmentGuestBinding;
import cn.gitstars.app.network.Json;

public final class GuestFragment extends Fragment {
    public GuestFragment() { super(R.layout.fragment_guest); }

    @Override public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        var binding = FragmentGuestBinding.bind(view);
        var accounts = GitStarsApp.from(view.getContext()).accounts();
        binding.login.setOnClickListener(v -> LoginActivity.open(v.getContext()));
        binding.retry.setOnClickListener(v -> accounts.restore());
        binding.logout.setOnClickListener(v -> accounts.logout());
        binding.switchAccount.setOnClickListener(v -> {
            accounts.logout();
            LoginActivity.open(v.getContext());
        });
        accounts.changes().observe(getViewLifecycleOwner(), account -> {
            binding.accountTitle.setText(account.signedIn() ? R.string.account_ready : R.string.guest_title);
            binding.intro.setText(account.signedIn() ? Json.str(account.me(), "nickname")
                    : Json.or(account.notice(), getString(account.restoring() ? R.string.restoring : R.string.guest_intro)));
            binding.login.setVisibility(account.signedIn() ? View.GONE : View.VISIBLE);
            binding.login.setEnabled(!account.restoring());
            binding.retry.setVisibility(account.retryRestore() ? View.VISIBLE : View.GONE);
            binding.logout.setVisibility(account.signedIn() ? View.VISIBLE : View.GONE);
            binding.switchAccount.setVisibility(account.signedIn() ? View.VISIBLE : View.GONE);
        });
    }
}
