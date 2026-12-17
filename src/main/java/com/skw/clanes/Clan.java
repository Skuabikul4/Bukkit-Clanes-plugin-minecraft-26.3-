package com.skw.clanes;

import net.kyori.adventure.text.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Datos de un clan. */
public final class Clan {

    public static final class Member {
        private final UUID uuid;
        private String name;
        private Role role;
        private final long joined;

        public Member(UUID uuid, String name, Role role, long joined) {
            this.uuid = uuid;
            this.name = name;
            this.role = role;
            this.joined = joined;
        }

        public UUID uuid() {
            return uuid;
        }

        public String name() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public Role role() {
            return role;
        }

        public void setRole(Role role) {
            this.role = role;
        }

        public long joined() {
            return joined;
        }
    }

    private final String id;
    private String display;
    private String description = "";
    private boolean open;
    private final long created;
    private final Map<UUID, Member> members = new LinkedHashMap<>();

    public Clan(String id, String display, long created) {
        this.id = id;
        this.display = display;
        this.created = created;
    }

    public String getId() {
        return id;
    }

    public String getDisplay() {
        return display;
    }

    public void setDisplay(String display) {
        this.display = display;
    }

    public Component displayComponent() {
        return ColorUtil.parse(display);
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description == null ? "" : description;
    }

    public boolean isOpen() {
        return open;
    }

    public void setOpen(boolean open) {
        this.open = open;
    }

    public long getCreated() {
        return created;
    }

    public Map<UUID, Member> members() {
        return members;
    }

    public Member member(UUID uuid) {
        return members.get(uuid);
    }

    public Role roleOf(UUID uuid) {
        Member m = members.get(uuid);
        return m == null ? null : m.role();
    }

    public int size() {
        return members.size();
    }

    public Member leader() {
        for (Member m : members.values()) {
            if (m.role() == Role.LEADER) return m;
        }
        return null;
    }
}
