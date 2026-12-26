package cn.gitstars.app.ui.compare;

import android.app.Application;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import cn.gitstars.app.R;
import cn.gitstars.app.data.detail.DetailRepository;
import cn.gitstars.app.databinding.FragmentCompareBinding;
import cn.gitstars.app.ui.Views;

/** View-scoped public lookups. An active comparison stays attached to its frozen plan. */
final class RadarPanel implements AutoCloseable {
    private final Application application;
    private final FragmentCompareBinding binding;
    private final List<DetailRepository> requests = new ArrayList<>();
    private List<String> names = Collections.emptyList();
    private int pending;
    private boolean failed;

    RadarPanel(Application application, FragmentCompareBinding binding) {
        this.application = application;
        this.binding = binding;
        // Keep an empty chart compact. The real plot measures its own axes and legend.
        display(null);
        binding.radarRetry.setOnClickListener(v -> load(names));
    }

    void bind(List<String> selection) {
        if (!selection.equals(names)) load(selection);
    }

    private void load(List<String> selection) {
        close();
        names = selection;
        display(null);
        Views.show(binding.radarRetry, false);
        Views.show(binding.radarRules, false);
        if (names.size() < 2 || names.size() > 4) {
            binding.radarNote.setText(R.string.compare_radar_need);
            return;
        }
        binding.radarNote.setText(R.string.compare_radar_loading);
        failed = false;
        pending = names.size();
        int[][] scores = new int[names.size()][];
        for (int i = 0; i < names.size(); i++) {
            int index = i;
            var request = DetailRepository.create(application, names.get(i));
            requests.add(request);
            request.detail.load(state -> {
                if (state.loading()) return;
                if (state.data() != null) scores[index] = RadarEstimate.scores(state.data());
                else failed = true;
                request.close();
                if (--pending != 0) return;
                boolean complete = true;
                for (int[] row : scores) if (row == null) complete = false;
                if (complete) display(scores);
                Views.show(binding.radarRetry, failed);
                Views.show(binding.radarRules, complete);
                binding.radarNote.setText(complete ? R.string.compare_radar_disclaimer
                        : failed ? R.string.compare_radar_failed : R.string.compare_radar_missing);
            });
        }
    }

    private void display(int[][] scores) {
        var params = binding.radar.getLayoutParams();
        params.height = scores == null ? binding.getRoot().getResources().getDimensionPixelSize(R.dimen.gs_touch_min)
                : android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
        binding.radar.setLayoutParams(params);
        binding.radar.setData(scores == null ? null : names.toArray(new String[0]), scores);
    }

    @Override public void close() {
        for (var request : requests) request.close();
        requests.clear();
        names = Collections.emptyList();
    }
}
