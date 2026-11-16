package de.papplic.ccr.ai;

public enum DataBoundary {
    LOCAL, INTERNAL, EXTERNAL;

    public boolean within(DataBoundary max) {
        return ordinal() <= max.ordinal();
    }
}
