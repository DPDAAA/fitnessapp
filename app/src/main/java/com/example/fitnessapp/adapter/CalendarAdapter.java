package com.example.fitnessapp.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;
import com.example.fitnessapp.R;
import com.example.fitnessapp.model.CalendarDay;
import com.google.android.material.card.MaterialCardView;

import java.util.List;

public class CalendarAdapter extends RecyclerView.Adapter<CalendarAdapter.ViewHolder> {

    private List<CalendarDay> days;
    private OnDayClickListener listener;

    public interface OnDayClickListener {
        void onDayClick(CalendarDay day);
    }

    public CalendarAdapter(List<CalendarDay> days, OnDayClickListener listener) {
        this.days = days;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_calendar_day, parent, false);
        return new ViewHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        CalendarDay day = days.get(position);
        
        View cell = holder.itemView;
        boolean visible = day.isCurrentMonth();
        int count = day.getSessions().size();
        int color = !visible ? android.R.color.transparent
                : count > 0 ? R.color.calendar_trained : R.color.black_surface_light;
        holder.cardDay.setCardBackgroundColor(ContextCompat.getColor(cell.getContext(), color));
        holder.tvDayNumber.setText(visible ? String.valueOf(day.getDay()) : "");
        cell.setContentDescription(count == 0 ? null : cell.getContext().getString(R.string.calendar_day_training,
                day.getDay(), cell.getResources().getQuantityString(R.plurals.workout_count, count, count)));
        cell.setOnClickListener(count == 0 ? null : v -> listener.onDayClick(day));
        cell.setClickable(count > 0);
    }

    @Override
    public int getItemCount() {
        return days.size();
    }
    
    public void updateData(List<CalendarDay> newDays) {
        int oldSize = days.size();
        days = newDays;
        int shared = Math.min(oldSize, days.size());
        notifyItemRangeChanged(0, shared);
        if (oldSize > shared) notifyItemRangeRemoved(shared, oldSize - shared);
        if (days.size() > shared) notifyItemRangeInserted(shared, days.size() - shared);
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        MaterialCardView cardDay;
        TextView tvDayNumber;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            cardDay = itemView.findViewById(R.id.card_day);
            tvDayNumber = itemView.findViewById(R.id.tv_day_number);
        }
    }
}
