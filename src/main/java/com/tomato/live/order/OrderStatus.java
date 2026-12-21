package com.tomato.live.order;

/** Order life cycle. Each status knows which timestamp column records when it was reached. */
public enum OrderStatus {
    PLACED("created_at"),
    ACCEPTED("accepted_at"),
    READY("ready_at"),
    PICKED_UP("picked_up_at"),
    DELIVERED("delivered_at"),
    CANCELLED("cancelled_at");

    private final String timestampColumn;

    OrderStatus(String timestampColumn) {
        this.timestampColumn = timestampColumn;
    }

    /** A fixed column name from this enum, never from user input, so it is safe to put in SQL. */
    public String timestampColumn() {
        return timestampColumn;
    }

    public boolean isTerminal() {
        return this == DELIVERED || this == CANCELLED;
    }

    public boolean isBeforeReady() {
        return this == PLACED || this == ACCEPTED;
    }
}
