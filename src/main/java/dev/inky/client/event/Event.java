package dev.inky.client.event;

public abstract class Event {
    private boolean cancelled = false;

    public void cancel()         { cancelled = true; }
    public boolean isCancelled() { return cancelled; }
}
