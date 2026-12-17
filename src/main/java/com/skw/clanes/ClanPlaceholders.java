package com.skw.clanes;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Expansion de PlaceholderAPI: %clanes_...%
 *
 * Tu clan:        %clanes_team_<variable>%
 * Cualquier clan: %clanes_clan_<id>_<variable>%
 * Ranking:        %clanes_top_<n>_<variable>%
 * Globales:       %clanes_total%
 */
public final class ClanPlaceholders extends PlaceholderExpansion {

    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(ZoneId.systemDefault());

    /** Variables a nivel de clan (sirven para team, clan_<id> y top_<n>). */
    private static final List<String> CLAN_KEYS = List.of(
            "id",
            "displayname", "displayname_plain", "displayname_raw",
            "description", "description_plain", "description_raw",
            "prefix", "prefix_plain",
            "members", "members_online", "members_max",
            "coleaders", "admins", "mods",
            "open", "type", "leader", "created", "position");

    /** Variables a nivel de jugador (solo con team). */
    private static final Set<String> MEMBER_KEYS = Set.of(
            "has", "role", "role_colored", "role_weight", "joined", "invites",
            "is_leader", "is_co_leader", "is_admin", "is_mod", "is_member", "is_staff");

    private static final Set<String> NUMBER_KEYS = Set.of(
            "members", "members_online", "members_max", "coleaders", "admins", "mods",
            "position", "role_weight", "invites");

    private static final Set<String> BOOL_KEYS = Set.of(
            "has", "open", "is_leader", "is_co_leader", "is_admin", "is_mod", "is_member", "is_staff");

    private final ClanesPlugin plugin;
    private final ClanManager mgr;

    public ClanPlaceholders(ClanesPlugin plugin, ClanManager mgr) {
        this.plugin = plugin;
        this.mgr = mgr;
    }

    @Override
    public String getIdentifier() {
        return "clanes";
    }

    @Override
    public String getAuthor() {
        return "SKW";
    }

    @Override
    public String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        if (params == null) return null;
        final String p = normalize(params.toLowerCase(Locale.ROOT));
        if (Bukkit.isPrimaryThread()) return resolve(player, p);
        // Otros plugins (chat, tab...) pueden pedir variables fuera del hilo principal
        try {
            return Bukkit.getScheduler().callSyncMethod(plugin, () -> resolve(player, p)).get(500, TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            return "";
        }
    }

    /** Acepta tambien la variable escrita como "displaymame". */
    private static String normalize(String s) {
        return s.replace("displaymame", "displayname");
    }

    private String none() {
        return plugin.getConfig().getString("placeholders.no-clan", "");
    }

    private String resolve(OfflinePlayer player, String p) {
        if (p.equals("total") || p.equals("total_clans")) return String.valueOf(mgr.allClans().size());
        if (p.startsWith("team_")) return team(player, p.substring(5));
        if (p.startsWith("top_")) return top(p.substring(4));
        if (p.startsWith("clan_")) return other(p.substring(5));
        return null;
    }

    // ------------------------------------------------------------------ team_*

    private String team(OfflinePlayer player, String key) {
        UUID uuid = player == null ? null : player.getUniqueId();
        Clan c = uuid == null ? null : mgr.getClanOf(uuid);

        if (!CLAN_KEYS.contains(key) && !MEMBER_KEYS.contains(key)) return null;

        if (key.equals("invites")) return uuid == null ? "0" : String.valueOf(mgr.invitesFor(uuid).size());
        if (key.equals("has")) return String.valueOf(c != null);

        if (c == null) {
            if (BOOL_KEYS.contains(key)) return "false";
            if (NUMBER_KEYS.contains(key)) return "0";
            return none();
        }

        String v = clanValue(c, key);
        if (v != null) return v;

        Clan.Member m = c.member(uuid);
        if (m == null) return none();
        Role r = m.role();
        return switch (key) {
            case "role" -> r.label();
            case "role_colored" -> ColorUtil.componentToSection(r.component());
            case "role_weight" -> String.valueOf(r.weight());
            case "joined" -> DATE.format(Instant.ofEpochMilli(m.joined()));
            case "is_leader" -> String.valueOf(r == Role.LEADER);
            case "is_co_leader" -> String.valueOf(r == Role.CO_LEADER);
            case "is_admin" -> String.valueOf(r == Role.ADMIN);
            case "is_mod" -> String.valueOf(r == Role.MOD);
            case "is_member" -> String.valueOf(r == Role.MEMBER);
            case "is_staff" -> String.valueOf(r.weight() >= Role.MOD.weight());
            default -> null;
        };
    }

    // ------------------------------------------------------------------ top_<n>_*

    private String top(String rest) {
        int us = rest.indexOf('_');
        if (us <= 0) return null;
        int n;
        try {
            n = Integer.parseInt(rest.substring(0, us));
        } catch (NumberFormatException e) {
            return null;
        }
        String key = rest.substring(us + 1);
        if (!CLAN_KEYS.contains(key)) return null;
        List<Clan> all = mgr.allClans();
        if (n < 1 || n > all.size()) {
            if (BOOL_KEYS.contains(key)) return "false";
            if (NUMBER_KEYS.contains(key)) return "0";
            return none();
        }
        return clanValue(all.get(n - 1), key);
    }

    // ------------------------------------------------------------------ clan_<id>_*

    private String other(String rest) {
        // el ID puede tener "_", asi que se busca la variable por el final
        List<String> keys = new ArrayList<>(CLAN_KEYS);
        keys.sort((a, b) -> Integer.compare(b.length(), a.length()));
        for (String k : keys) {
            String suffix = "_" + k;
            if (rest.length() > suffix.length() && rest.endsWith(suffix)) {
                String id = rest.substring(0, rest.length() - suffix.length());
                Clan c = mgr.getClan(id);
                if (c == null) {
                    if (BOOL_KEYS.contains(k)) return "false";
                    if (NUMBER_KEYS.contains(k)) return "0";
                    return none();
                }
                return clanValue(c, k);
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ valores de clan

    private String clanValue(Clan c, String key) {
        return switch (key) {
            case "id" -> c.getId();
            case "displayname" -> ColorUtil.toSection(c.getDisplay());
            case "displayname_plain" -> ColorUtil.strip(c.getDisplay());
            case "displayname_raw" -> c.getDisplay();
            case "description" -> ColorUtil.toSection(c.getDescription());
            case "description_plain" -> ColorUtil.strip(c.getDescription());
            case "description_raw" -> c.getDescription();
            case "prefix" -> ColorUtil.toSection(c.getDisplay()) + "\u00A7r ";
            case "prefix_plain" -> ColorUtil.strip(c.getDisplay()) + " ";
            case "members" -> String.valueOf(c.size());
            case "members_online" -> String.valueOf(online(c));
            case "members_max" -> String.valueOf(mgr.maxMembers());
            case "coleaders" -> String.valueOf(count(c, Role.CO_LEADER));
            case "admins" -> String.valueOf(count(c, Role.ADMIN));
            case "mods" -> String.valueOf(count(c, Role.MOD));
            case "open" -> String.valueOf(c.isOpen());
            case "type" -> c.isOpen() ? "Abierto" : "Por invitación";
            case "leader" -> c.leader() == null ? "" : c.leader().name();
            case "created" -> DATE.format(Instant.ofEpochMilli(c.getCreated()));
            case "position" -> String.valueOf(mgr.allClans().indexOf(c) + 1);
            default -> null;
        };
    }

    private static int online(Clan c) {
        int n = 0;
        for (UUID u : c.members().keySet()) {
            if (Bukkit.getPlayer(u) != null) n++;
        }
        return n;
    }

    private static int count(Clan c, Role role) {
        int n = 0;
        for (Clan.Member m : c.members().values()) {
            if (m.role() == role) n++;
        }
        return n;
    }
}
