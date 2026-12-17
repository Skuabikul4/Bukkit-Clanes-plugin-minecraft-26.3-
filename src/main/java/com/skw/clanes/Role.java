package com.skw.clanes;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import java.util.Locale;

/** Rangos dentro de un clan, de menor a mayor. */
public enum Role {
    MEMBER(1, "Miembro", NamedTextColor.GRAY),
    MOD(2, "Mod", NamedTextColor.AQUA),
    ADMIN(3, "Admin", NamedTextColor.LIGHT_PURPLE),
    CO_LEADER(4, "Co-líder", NamedTextColor.RED),
    LEADER(5, "Líder", NamedTextColor.GOLD);

    private final int weight;
    private final String label;
    private final NamedTextColor color;

    Role(int weight, String label, NamedTextColor color) {
        this.weight = weight;
        this.label = label;
        this.color = color;
    }

    public int weight() {
        return weight;
    }

    public String label() {
        return label;
    }

    public NamedTextColor color() {
        return color;
    }

    public Component component() {
        return Component.text(label, color);
    }

    public static Role parse(String name, Role def) {
        if (name == null) return def;
        try {
            return valueOf(name.trim().toUpperCase(Locale.ROOT).replace('-', '_'));
        } catch (IllegalArgumentException e) {
            return def;
        }
    }
}
