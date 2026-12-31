package com.example.fitnessapp.adapter;

import android.app.AlertDialog;
import android.os.Bundle;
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
import com.example.fitnessapp.ui.WorkoutQuery;
import com.example.fitnessapp.ui.SetWriter;
import com.example.fitnessapp.storage.WorkoutRows;
import java.util.IdentityHashMap;
import android.view.inputmethod.EditorInfo;
import android.widget.Toast;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.ViewCompat;
import java.math.BigDecimal;
import com.google.android.material.card.MaterialCardView;
import java.util.List;

public class ActiveExerciseAdapter extends RecyclerView.Adapter<ActiveExerciseAdapter.ExerciseViewHolder> {

    private List<SessionExercise> exercises;
    private Bundle pendingInput;
    private final WorkoutRows rows;
    private final WorkoutQuery query;
    private final Runnable onProgress, reloadAfterError;
    private final IdentityHashMap<WorkoutSet, SetWriter> writers = new IdentityHashMap<>();
    private final java.util.function.Consumer<WorkoutSet> onNoteClick;

    public ActiveExerciseAdapter(WorkoutRows rows, WorkoutQuery query, Runnable onProgress,
                                 Runnable reloadAfterError, java.util.function.Consumer<WorkoutSet> onNoteClick) {
        this.exercises = rows.exercises;
        this.rows = rows;
        this.query = query;
        this.reloadAfterError = reloadAfterError;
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
        
        List<WorkoutSet> previousSets = rows.previous.get(exercise.getId());
        View label = holder.itemView.findViewById(R.id.previous_label);
        label.setOnClickListener(v -> Toast.makeText(v.getContext(), R.string.active_hint, Toast.LENGTH_SHORT).show());
        holder.btnDelete.setOnClickListener(v -> {
            new AlertDialog.Builder(v.getContext(), android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.exercise_delete)
                .setMessage(R.string.exercise_delete_message)
                .setPositiveButton(R.string.action_delete, (d, w) -> {
                    query.run(repo -> repo.sessions.deleteSessionExercise(exercise.getId()), deleted -> {
                        if (!deleted) { query.showError(); return; }
                        int pos = exercises.indexOf(exercise);
                        if (pos < 0) return;
                        exercises.remove(pos);
                        rows.sets.remove(exercise.getId());
                        for (int i = 0; i < exercises.size(); i++) exercises.get(i).setOrderIndex(i);
                        notifyItemRemoved(pos);
                        onProgress.run();
                    });
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
        });
        
        List<WorkoutSet> sets = rows.sets.get(exercise.getId());
        // A blank first row should never create a database record just by scrolling.
        if (sets.isEmpty()) sets.add(new WorkoutSet(exercise.getId(), 1, null, null, false));
        holder.setsContainer.removeAllViews();
        for (WorkoutSet set : sets) {
            addRow(holder, set, previousSets);
        }
        holder.btnAddSet.setEnabled(true);
        holder.btnAddSet.setText(R.string.active_new_set);
        if (isBlank(sets.get(0))) {
            int count = previousSets.size();
            holder.btnAddSet.setText(count == 0 ? holder.itemView.getResources().getString(R.string.active_first)
                    : holder.itemView.getResources().getQuantityString(R.plurals.active_copy_all, count, count));
        }
        holder.btnAddSet.setOnClickListener(v -> {
            WorkoutSet last = sets.get(sets.size() - 1);
            if (isBlank(last)) {
                if (!previousSets.isEmpty()) {
                    v.setEnabled(false);
                    query.run(repo -> {
                        if (!repo.sets.copyPreviousSets(exercise.getId(), previousSets)) return null;
                        return repo.sets.getSetsForSessionExercise(exercise.getId());
                    }, copied -> {
                        v.setEnabled(true);
                        if (copied == null) { reloadAfterError.run(); return; }
                        rows.sets.put(exercise.getId(), copied);
                        refreshExercise(exercise.getId());
                    }, reloadAfterError);
                    return;
                }
                EditText weight = holder.setsContainer.findViewById(R.id.edit_weight);
                weight.requestFocus();
                ViewCompat.getWindowInsetsController(weight).show(WindowInsetsCompat.Type.ime());
                return;
            }
            WorkoutSet next = new WorkoutSet(exercise.getId(), sets.size() + 1, last.getReps(), last.getWeight(), false);
            save(next, null);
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

    public int completedCount() {
        int count = 0;
        for (List<WorkoutSet> sets : rows.sets.values()) {
            for (WorkoutSet set : sets) if (set.isCompleted()) count++;
        }
        return count;
    }

    public void updateNote(long exerciseId, long id, String note) {
        List<WorkoutSet> sets = rows.sets.get(exerciseId);
        if (sets == null) return;
        for (WorkoutSet set : sets) if (set.getId() == id) set.setNote(note);
        refreshExercise(exerciseId);
    }

    private boolean isBlank(WorkoutSet set) {
        return set.getId() == 0 && !writers.containsKey(set);
    }

    private void save(WorkoutSet set, Runnable afterSave) {
        SetWriter writer = writers.computeIfAbsent(set, row -> new SetWriter(query, row.getId()));
        writer.save(set, afterSave, reloadAfterError);
    }

    // The same view IDs occur in every row. Restore by database identity, not adapter position.
    public Bundle saveInput(View focused) {
        if (!(focused instanceof EditText) || !(focused.getTag() instanceof WorkoutSet)) return pendingInput;
        EditText input = (EditText) focused;
        WorkoutSet set = (WorkoutSet) input.getTag();
        Bundle draft = new Bundle();
        draft.putLong("exercise", set.getSessionExerciseId());
        draft.putLong("set", set.getId());
        draft.putInt("number", set.getSetNumber());
        draft.putInt("field", input.getId());
        draft.putString("text", input.getText().toString());
        draft.putInt("cursor", input.getSelectionStart());
        return draft;
    }

    public void restoreInput(Bundle draft) {
        pendingInput = draft;
    }

    private void bindInput(WorkoutSet set, EditText weight, EditText reps) {
        weight.setTag(set);
        reps.setTag(set);
        Bundle draft = pendingInput;
        if (draft == null || draft.getLong("exercise") != set.getSessionExerciseId()) return;
        // A newly edited row may still be waiting for its INSERT to return an ID.
        long id = draft.getLong("set");
        if (id > 0 ? id != set.getId() : draft.getInt("number") != set.getSetNumber()) return;
        pendingInput = null;
        EditText field = draft.getInt("field") == weight.getId() ? weight : reps;
        field.setText(draft.getString("text"));
        field.post(() -> {
            if (!field.isAttachedToWindow() || field.getTag() != set) return;
            field.requestFocus();
            field.setSelection(Math.max(0, Math.min(draft.getInt("cursor"), field.length())));
        });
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
            holder.btnAddSet.setText(R.string.active_new_set);
            if (set.getId() > 0) onNoteClick.accept(set);
            else save(set, () -> onNoteClick.accept(set));
        });

        SetInput input = new SetInput(set, weight, reps, holder.btnAddSet);
        input.display(set);
        bindInput(set, weight, reps);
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
                    .setPositiveButton(R.string.action_delete, (dialog, which) -> {
                        query.run(repo -> repo.sets.deleteWorkoutSet(set.getId()), deleted -> {
                            if (!deleted) { query.showError(); return; }
                            List<WorkoutSet> remaining = rows.sets.get(set.getSessionExerciseId());
                            if (remaining == null) return;
                            remaining.remove(set);
                            writers.remove(set);
                            for (int i = 0; i < remaining.size(); i++) remaining.get(i).setSetNumber(i + 1);
                            refreshExercise(set.getSessionExerciseId());
                            onProgress.run();
                        });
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
                save(set, null);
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
