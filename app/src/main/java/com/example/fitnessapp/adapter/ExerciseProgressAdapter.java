package com.example.fitnessapp.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.example.fitnessapp.R;
import com.example.fitnessapp.model.ExerciseProgressEntry;
import com.example.fitnessapp.model.WorkoutSet;
import com.example.fitnessapp.util.SettingsManager;
import com.example.fitnessapp.util.TimeUtils;
import java.util.List;

public class ExerciseProgressAdapter extends RecyclerView.Adapter<ExerciseProgressAdapter.ViewHolder> {

    private List<ExerciseProgressEntry> entries;
    private SettingsManager settingsManager;

    public ExerciseProgressAdapter(List<ExerciseProgressEntry> entries, SettingsManager settingsManager) {
        this.entries = entries;
        this.settingsManager = settingsManager;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_progress_entry, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        ExerciseProgressEntry entry = entries.get(position);
        holder.tvDate.setText(TimeUtils.formatDate(entry.getStartTimeMs()) + " · " + setsSummary(entry));
        
        holder.setsContainer.removeAllViews();
        List<WorkoutSet> sets = entry.getCompletedSets();
        
        for (WorkoutSet set : sets) {
            View setView = LayoutInflater.from(holder.setsContainer.getContext())
                    .inflate(R.layout.item_session_detail_set, holder.setsContainer, false);
            
            View noteButton = setView.findViewById(R.id.btn_set_note);
            noteButton.setVisibility(set.getNote().isEmpty() ? View.GONE : View.VISIBLE);
            noteButton.setContentDescription(setView.getContext().getString(R.string.set_note_read));
            noteButton.setOnClickListener(v -> new android.app.AlertDialog.Builder(v.getContext())
                    .setTitle(R.string.set_note_title).setMessage(set.getNote())
                    .setPositiveButton(android.R.string.ok, null).show());
            TextView tvNum = setView.findViewById(R.id.tv_set_number);
            TextView tvWeight = setView.findViewById(R.id.tv_weight);
            TextView tvReps = setView.findViewById(R.id.tv_reps);
            setView.findViewById(R.id.img_check_indicator).setVisibility(View.GONE); // No check needed here
            
            tvNum.setText(String.valueOf(set.getSetNumber()));
            
            String wStr = set.getWeight() != null ? settingsManager.formatWeightDisplay(set.getWeight()) : "-";
            String rStr = set.getReps() != null ? String.valueOf(set.getReps()) : "-";
            
            tvWeight.setText(wStr);
            tvReps.setText(rStr + " Reps");
            
            holder.setsContainer.addView(setView);
        }
    }

    private String setsSummary(ExerciseProgressEntry entry) {
        return entry.getCompletedSets().size() + " Sätze · " + entry.getTotalReps() + " Wdh.\nVolumen: "
                + (entry.getHeaviestSet() == null ? "–" : SettingsManager.formatVolume(entry.getVolume()));
    }

    @Override
    public int getItemCount() {
        return entries.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        TextView tvDate;
        LinearLayout setsContainer;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            tvDate = itemView.findViewById(R.id.tv_date);
            setsContainer = itemView.findViewById(R.id.layout_sets_container);
        }
    }
}