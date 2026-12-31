package com.example.fitnessapp.adapter;

import android.app.AlertDialog;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;
import com.example.fitnessapp.R;
import com.example.fitnessapp.model.SessionExercise;
import com.example.fitnessapp.model.WorkoutSet;
import com.example.fitnessapp.storage.WorkoutRepository;
import android.view.inputmethod.EditorInfo;
import android.widget.Toast;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.ViewCompat;
import java.math.BigDecimal;
import com.google.android.material.card.MaterialCardView;
import java.util.List;

public class ActiveExerciseAdapter extends RecyclerView.Adapter<ActiveExerciseAdapter.ExerciseViewHolder> {

    private List<SessionExercise> exercises;
    private WorkoutRepository repo;
    private final Runnable onProgress;
    private java.util.function.Consumer<WorkoutSet> onNoteClick;
    public ActiveExerciseAdapter(List<SessionExercise> exercises, WorkoutRepository repo, Runnable onProgress, java.util.function.Consumer<WorkoutSet> onNoteClick) {
        this.exercises = exercises;
        this.repo = repo;
        this.onProgress = onProgress;
        this.onNoteClick = onNoteClick;
    }

    public List<SessionExercise> getExercises() {
        return exercises;
    }

    @NonNull
    @Override
    public ExerciseViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_active_exercise, parent, false);
        return new ExerciseViewHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull ExerciseViewHolder holder, int position) {
        SessionExercise exercise = exercises.get(position);
        holder.tvName.setText(exercise.getName());
        holder.tvMuscle.setText(exercise.getMuscleGroup());
        
        List<WorkoutSet> previousSets = repo.getPreviousSetsForExercise(exercise.getExerciseId(), exercise.getName());
        View label = holder.itemView.findViewById(R.id.previous_label);
        label.setOnClickListener(v -> Toast.makeText(v.getContext(), R.string.active_hint, Toast.LENGTH_SHORT).show());
        holder.btnDelete.setOnClickListener(v -> {
            new AlertDialog.Builder(v.getContext(), android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Übung löschen")
                .setMessage("Diese Übung inkl. aller bereits eingetragenen Sätze löschen?")
                .setPositiveButton("Löschen", (d, w) -> {
                    int pos = holder.getAdapterPosition();
                    if (pos != RecyclerView.NO_POSITION) {
                        if (!repo.deleteSessionExercise(exercise.getId())) {
                            Toast.makeText(v.getContext(), "Übung konnte nicht gelöscht werden.", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        exercises.remove(pos);
                        for (int i = 0; i < exercises.size(); i++) exercises.get(i).setOrderIndex(i);
                        notifyItemRemoved(pos);
                        onProgress.run();
                    }
                })
                .setNegativeButton("Abbrechen", null)
                .show();
        });
        
        List<WorkoutSet> sets = repo.getSetsForSessionExercise(exercise.getId());
        // A blank first row should never create a database record just by scrolling.
        if (sets.isEmpty()) sets.add(new WorkoutSet(exercise.getId(), 1, null, null, false));
        holder.setsContainer.removeAllViews();
        for (WorkoutSet set : sets) {
            addRow(holder, set, previousSets);
        }
        holder.btnAddSet.setText(R.string.active_new_set);
        if (sets.get(0).getId() == 0) {
            int count = previousSets.size();
            holder.btnAddSet.setText(count == 0 ? holder.itemView.getResources().getString(R.string.active_first)
                    : holder.itemView.getResources().getQuantityString(R.plurals.active_copy_all, count, count));
        }
        holder.btnAddSet.setOnClickListener(v -> {
            WorkoutSet last = sets.get(sets.size() - 1);
            if (last.getId() == 0) {
                if (!previousSets.isEmpty()) {
                    if (!repo.copyPreviousSets(exercise.getId(), previousSets)) {
                        Toast.makeText(v.getContext(), R.string.active_error, Toast.LENGTH_SHORT).show();
                    }
                    refreshExercise(exercise.getId());
                    return;
                }
                EditText weight = holder.setsContainer.findViewById(R.id.edit_weight);
                weight.requestFocus();
                ViewCompat.getWindowInsetsController(weight).show(WindowInsetsCompat.Type.ime());
                return;
            }
            WorkoutSet next = new WorkoutSet(exercise.getId(), sets.size() + 1, last.getReps(), last.getWeight(), false);
            if (!save(next, v)) return;
            sets.add(next);
            addRow(holder, next, previousSets);
        });
    }

    public void refreshExercise(long exerciseId) {
        for (int i = 0; i < exercises.size(); i++) {
            if (exercises.get(i).getId() == exerciseId) {
                notifyItemChanged(i);
                return;
            }
        }
    }

    private boolean save(WorkoutSet set, View view) {
        if (set.getId() == 0) {
            long id = repo.insertWorkoutSet(set);
            if (id > 0) {
                set.setId(id);
                return true;
            }
        } else if (repo.updateWorkoutSet(set) == 1) {
            return true;
        }
        Toast.makeText(view.getContext(), R.string.active_error, Toast.LENGTH_SHORT).show();
        return false;
    }

    private static String weightText(Double weight) {
        return weight == null ? "" : BigDecimal.valueOf(weight).stripTrailingZeros().toPlainString().replace('.', ',');
    }

    private void addRow(ExerciseViewHolder holder, WorkoutSet set, List<WorkoutSet> previousSets) {
        LinearLayout container = holder.setsContainer;
        View row = LayoutInflater.from(container.getContext()).inflate(R.layout.item_active_set, container, false);
        TextView number = row.findViewById(R.id.tv_set_number);
        number.setText(String.valueOf(set.getSetNumber()));
        EditText weight = row.findViewById(R.id.edit_weight);
        EditText reps = row.findViewById(R.id.edit_reps);
        MaterialCardView check = row.findViewById(R.id.card_check);
        TextView previous = row.findViewById(R.id.set_previous);
        ImageButton note = row.findViewById(R.id.btn_set_note);
        note.setColorFilter(ContextCompat.getColor(row.getContext(),
                set.getNote().isEmpty() ? R.color.text_secondary : R.color.active_accent));
        note.setContentDescription(row.getContext().getString(
                set.getNote().isEmpty() ? R.string.set_note_add : R.string.set_note_edit));
        note.setOnClickListener(v -> {
            if (set.getId() > 0 || save(set, row)) {
                holder.btnAddSet.setText(R.string.active_new_set);
                onNoteClick.accept(set);
            }
        });

        SetInput input = new SetInput(set, weight, reps, holder.btnAddSet);
        input.display(set);
        weight.addTextChangedListener(input);
        reps.addTextChangedListener(input);
        weight.setOnFocusChangeListener((v, focused) -> {
            if (!focused && weight.getError() == null) input.formatWeight();
        });
        weight.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_NEXT) return false;
            reps.requestFocus();
            return true;
        });

        previous.setText("–");
        int index = set.getSetNumber() - 1;
        if (index >= 0 && index < previousSets.size()) {
            WorkoutSet source = previousSets.get(index);
            if (source.getWeight() != null || source.getReps() != null) {
                String label = (source.getWeight() == null ? "–" : weightText(source.getWeight()))
                        + " × " + (source.getReps() == null ? "–" : source.getReps());
                previous.setText(label);
                previous.setTextColor(ContextCompat.getColor(row.getContext(), R.color.active_accent));
                previous.setContentDescription(row.getContext().getString(R.string.active_copy, label));
                previous.setOnClickListener(v -> {
                    if (set.isCompleted()) return;
                    input.display(source);
                    input.persist();
                });
            }
        }

        Runnable render = () -> {
            boolean done = set.isCompleted();
            weight.setActivated(done);
            reps.setActivated(done);
            check.setCardBackgroundColor(ContextCompat.getColor(row.getContext(),
                    done ? R.color.active_done : R.color.black_surface_light));
            check.setContentDescription(row.getContext().getString(done ? R.string.active_undo : R.string.active_done));
            ImageView icon = row.findViewById(R.id.img_check);
            icon.setColorFilter(ContextCompat.getColor(row.getContext(), done ? R.color.text_primary : R.color.text_muted));
            previous.setEnabled(!done);
            previous.setAlpha(done ? 0.65f : 1f);
        };
        render.run();
        check.setOnClickListener(v -> {
            set.setCompleted(!set.isCompleted());
            if (!input.persist()) {
                set.setCompleted(!set.isCompleted());
                return;
            }
            input.display(set);
            render.run();
            onProgress.run();
            if (weight.hasFocus() || reps.hasFocus()) {
                row.clearFocus();
                ViewCompat.getWindowInsetsController(v).hide(WindowInsetsCompat.Type.ime());
            }
        });
        check.setOnLongClickListener(v -> {
            if (set.getId() == 0) return true;
            new AlertDialog.Builder(v.getContext(), android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle(R.string.active_delete)
                    .setPositiveButton("Löschen", (dialog, which) -> {
                        if (!repo.deleteWorkoutSet(set.getId())) {
                            Toast.makeText(v.getContext(), "Satz konnte nicht gelöscht werden.", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        refreshExercise(set.getSessionExerciseId());
                        onProgress.run();
                    })
                    .setNegativeButton(android.R.string.cancel, null).show();
            return true;
        });
        container.addView(row);
    }

    private class SetInput implements TextWatcher {
        private final WorkoutSet set;
        private final EditText weight, reps;
        private final Button addButton;
        private boolean binding;

        SetInput(WorkoutSet set, EditText weight, EditText reps, Button addButton) {
            this.addButton = addButton;
            this.set = set;
            this.weight = weight;
            this.reps = reps;
        }

        void formatWeight() {
            binding = true;
            weight.setText(weightText(set.getWeight()));
            binding = false;
        }

        void display(WorkoutSet source) {
            // Bind both fields before writing so a copied set is saved in one operation.
            binding = true;
            weight.setText(weightText(source.getWeight()));
            reps.setText(source.getReps() == null ? "" : source.getReps().toString());
            binding = false;
        }

        boolean persist() {
            String kg = weight.getText().toString().replace(',', '.');
            String count = reps.getText().toString();
            EditText field = weight;
            try {
                Double value = kg.isEmpty() ? null : Double.valueOf(kg);
                if (value != null && !Double.isFinite(value)) throw new NumberFormatException();
                field = reps;
                Integer repetitions = count.isEmpty() ? null : Integer.valueOf(count);
                set.setWeight(value);
                set.setReps(repetitions);
                boolean firstEdit = set.getId() == 0;
                if (!save(set, weight)) return false;
                if (firstEdit) addButton.setText(R.string.active_new_set);
                return true;
            } catch (NumberFormatException e) {
                field.setError(field.getContext().getString(R.string.active_invalid));
                return false;
            }
        }

        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
        @Override public void afterTextChanged(Editable s) {
            if (!binding) persist();
        }
    }

    public void swap(int fromPosition, int toPosition) {
        SessionExercise temp = exercises.remove(fromPosition);
        exercises.add(toPosition, temp);
        notifyItemMoved(fromPosition, toPosition);
    }

    @Override
    public int getItemCount() {
        return exercises.size();
    }

    static class ExerciseViewHolder extends RecyclerView.ViewHolder {
        TextView tvName, tvMuscle;
        ImageButton btnDelete;
        ImageView imgDrag;
        LinearLayout setsContainer;
        Button btnAddSet;

        public ExerciseViewHolder(@NonNull View itemView) {
            super(itemView);
            tvName = itemView.findViewById(R.id.tv_exercise_name);
            tvMuscle = itemView.findViewById(R.id.tv_muscle_group);
            btnDelete = itemView.findViewById(R.id.btn_delete);
            imgDrag = itemView.findViewById(R.id.img_drag);
            setsContainer = itemView.findViewById(R.id.layout_sets_container);
            btnAddSet = itemView.findViewById(R.id.btn_add_set);
        }
    }
}
