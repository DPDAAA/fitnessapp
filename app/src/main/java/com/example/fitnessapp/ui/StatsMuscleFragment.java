package com.example.fitnessapp.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.fitnessapp.R;
import com.example.fitnessapp.model.MuscleGroupStat;

import com.example.fitnessapp.util.SettingsManager;

import java.util.List;

public class StatsMuscleFragment extends Fragment {

    private WorkoutQuery query;
    private RecyclerView recycler;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_stats_muscle, container, false);
        query = new WorkoutQuery(requireContext(), getViewLifecycleOwner());
        recycler = view.findViewById(R.id.recycler_muscle_stats);
        recycler.setLayoutManager(new LinearLayoutManager(getContext()));
        return view;
    }

    @Override
    public void onResume() {
        super.onResume();
        loadData();
    }

    private void loadData() {
        query.load(repo -> repo.statistics.getMuscleGroupStats(System.currentTimeMillis() - 28 * 86400000L, System.currentTimeMillis()), stats -> {
            requireView().findViewById(R.id.stats_muscle_empty).setVisibility(stats.isEmpty() ? View.VISIBLE : View.GONE);
            recycler.setAdapter(new MuscleAdapter(stats));
        });
    }

    private class MuscleAdapter extends RecyclerView.Adapter<MuscleAdapter.ViewHolder> {
        private List<MuscleGroupStat> items;

        MuscleAdapter(List<MuscleGroupStat> items) {
            this.items = items;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_stats_muscle, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            MuscleGroupStat stat = items.get(position);
            holder.tvName.setText(stat.getMuscleGroup());
            
            holder.tvVolume.setText(SettingsManager.formatVolume(stat.getVolume()));
            
            int percent = (int) Math.round(stat.getSetPercentage());
            holder.tvPercentage.setText(getString(R.string.muscle_percent, percent));
            holder.progressBar.setProgress(percent);
            
            holder.tvStats.setText(getString(R.string.muscle_summary,
                    getResources().getQuantityString(R.plurals.workout_count, stat.getWorkouts(), stat.getWorkouts()),
                    getResources().getQuantityString(R.plurals.set_count, stat.getSets(), stat.getSets())));
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            TextView tvName, tvVolume, tvPercentage, tvStats;
            ProgressBar progressBar;

            ViewHolder(@NonNull View itemView) {
                super(itemView);
                tvName = itemView.findViewById(R.id.tv_muscle_name);
                tvVolume = itemView.findViewById(R.id.tv_muscle_volume);
                tvPercentage = itemView.findViewById(R.id.tv_muscle_percentage);
                tvStats = itemView.findViewById(R.id.tv_muscle_stats);
                progressBar = itemView.findViewById(R.id.progress_volume);
            }
        }
    }
}
