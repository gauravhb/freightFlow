package com.freightflow.booking;

/** Journey stages in order (BKG-007). Stored as the lowercase name. */
public enum Stage {
    road1("First mile"),
    terminal("At origin terminal"),
    rail("On rail"),
    arrived("At destination terminal"),
    road2("Last mile"),
    delivered("Delivered");

    private final String label;

    Stage(String label) { this.label = label; }

    public String label() { return label; }

    public boolean isOpen() { return this != delivered; }

    public boolean onTruck() { return this == road1 || this == road2; }
}
