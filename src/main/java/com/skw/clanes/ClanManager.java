package com.skw.clanes;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.regex.Pattern;

/**
 * Toda la logica de clanes. Los metodos que devuelven Component devuelven el ERROR
 * (sin prefijo) o null si todo salio bien. Ademas avisan a los demas afectados, pero
 * nunca al jugador que ejecuta la accion (eso lo hace el menu o el comando).
 * Se llama siempre desde el hilo principal.
 */
public final class ClanManager {

    public record Invite(String clanId, UUID inviter, String inviterName, long expiresAt) {
    }

    private static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9_]+");

    private final ClanesPlugin plugin;
    private final Messages msg;
    private final Path file;

    private final Map<String, Clan> clans = new LinkedHashMap<>();
    private final Map<UUID, String> playerClan = new LinkedHashMap<>();
    private final Map<UUID, Map<String, Invite>> invites = new LinkedHashMap<>();

    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Clanes-IO");
        t.setDaemon(true);
        return t;
    });

    // ajustes
    private int idMin = 2;
    private int idMax = 12;
    private int displayMax = 24;
    private int descMax = 60;
    private int maxMembers = 30;
    private long inviteExpireMs = 300_000L;
    private Set<String> reserved = new HashSet<>();
    private Role rankInvite = Role.MOD;
    private Role rankKick = Role.MOD;
    private Role rankRoles = Role.ADMIN;
    private Role rankSettings = Role.ADMIN;

    public ClanManager(ClanesPlugin plugin, Messages msg) {
        this.plugin = plugin;
        this.msg = msg;
        this.file = plugin.getDataFolder().toPath().resolve("data.yml");
        reloadSettings();
        load();
    }

    // ------------------------------------------------------------------ ajustes

    public void reloadSettings() {
        FileConfiguration c = plugin.getConfig();
        idMin = Math.max(1, c.getInt("clan.id.min-length", 2));
        idMax = Math.max(idMin, c.getInt("clan.id.max-length", 12));
        displayMax = Math.max(1, c.getInt("clan.display.max-visible-length", 24));
        descMax = Math.max(0, c.getInt("clan.description.max-visible-length", 60));
        maxMembers = Math.max(1, c.getInt("clan.max-members", 30));
        inviteExpireMs = Math.max(10, c.getInt("clan.invite-expire-seconds", 300)) * 1000L;
        Set<String> r = new HashSet<>();
        for (String s : c.getStringList("clan.id.reserved")) r.add(s.toLowerCase(Locale.ROOT));
        reserved = r;
        rankInvite = Role.parse(c.getString("ranks.invite"), Role.MOD);
        rankKick = Role.parse(c.getString("ranks.kick"), Role.MOD);
        rankRoles = Role.parse(c.getString("ranks.manage-roles"), Role.ADMIN);
        rankSettings = Role.parse(c.getString("ranks.edit-settings"), Role.ADMIN);
    }

    public int idMin() {
        return idMin;
    }

    public int idMax() {
        return idMax;
    }

    public int displayMax() {
        return displayMax;
    }

    public int descMax() {
        return descMax;
    }

    public int maxMembers() {
        return maxMembers;
    }

    // ------------------------------------------------------------------ persistencia

    private void load() {
        clans.clear();
        playerClan.clear();
        if (!Files.exists(file)) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file.toFile());
        ConfigurationSection root = y.getConfigurationSection("clans");
        if (root == null) return;
        long now = System.currentTimeMillis();
        for (String id : root.getKeys(false)) {
            ConfigurationSection cs = root.getConfigurationSection(id);
            if (cs == null) continue;
            Clan clan = new Clan(id.toLowerCase(Locale.ROOT), cs.getString("display", id), cs.getLong("created", now));
            clan.setDescription(cs.getString("description", ""));
            clan.setOpen(cs.getBoolean("open", false));
            ConfigurationSection ms = cs.getConfigurationSection("members");
            if (ms != null) {
                for (String key : ms.getKeys(false)) {
                    ConfigurationSection m = ms.getConfigurationSection(key);
                    if (m == null) continue;
                    try {
                        UUID uuid = UUID.fromString(key);
                        Clan.Member member = new Clan.Member(uuid, m.getString("name", "?"),
                                Role.parse(m.getString("role"), Role.MEMBER), m.getLong("joined", now));
                        clan.members().put(uuid, member);
                    } catch (IllegalArgumentException ignored) {
                        // uuid invalido
                    }
                }
            }
            if (clan.members().isEmpty()) continue;
            ensureLeader(clan);
            clans.put(clan.getId(), clan);
            for (UUID u : clan.members().keySet()) playerClan.put(u, clan.getId());
        }
    }

    /** Garantiza que el clan tenga exactamente un lider. */
    private void ensureLeader(Clan clan) {
        Clan.Member leader = null;
        for (Clan.Member m : clan.members().values()) {
            if (m.role() == Role.LEADER) {
                if (leader == null) {
                    leader = m;
                } else {
                    m.setRole(Role.CO_LEADER);
                }
            }
        }
        if (leader != null) return;
        Clan.Member best = null;
        for (Clan.Member m : clan.members().values()) {
            if (best == null
                    || m.role().weight() > best.role().weight()
                    || (m.role().weight() == best.role().weight() && m.joined() < best.joined())) {
                best = m;
            }
        }
        if (best != null) best.setRole(Role.LEADER);
    }

    private String serialize() {
        YamlConfiguration y = new YamlConfiguration();
        for (Clan c : clans.values()) {
            String base = "clans." + c.getId();
            y.set(base + ".display", c.getDisplay());
            y.set(base + ".description", c.getDescription());
            y.set(base + ".open", c.isOpen());
            y.set(base + ".created", c.getCreated());
            for (Clan.Member m : c.members().values()) {
                String mb = base + ".members." + m.uuid();
                y.set(mb + ".name", m.name());
                y.set(mb + ".role", m.role().name());
                y.set(mb + ".joined", m.joined());
            }
        }
        return y.saveToString();
    }

    private synchronized void write(String data) {
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("data.yml.tmp");
            Files.writeString(tmp, data, StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "No se pudo guardar data.yml", e);
        }
    }

    /** Guarda en segundo plano (en orden). */
    private void changed() {
        final String data = serialize();
        io.execute(() -> write(data));
    }

    public void shutdown() {
        io.shutdown();
        try {
            io.awaitTermination(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        write(serialize());
    }

    // ------------------------------------------------------------------ consultas

    public Clan getClan(String id) {
        return id == null ? null : clans.get(id.toLowerCase(Locale.ROOT));
    }

    public Clan getClanOf(UUID uuid) {
        String id = playerClan.get(uuid);
        return id == null ? null : clans.get(id);
    }

    public List<Clan> allClans() {
        List<Clan> list = new ArrayList<>(clans.values());
        list.sort(Comparator.comparingInt((Clan c) -> -c.size()).thenComparing(Clan::getId));
        return list;
    }

    // ------------------------------------------------------------------ permisos por rango

    public boolean canInvite(Role actor) {
        return actor != null && actor.weight() >= rankInvite.weight();
    }

    public boolean canKick(Role actor, Role target) {
        return actor != null && target != null
                && actor.weight() >= rankKick.weight()
                && actor.weight() > target.weight();
    }

    public boolean canEditSettings(Role actor) {
        return actor != null && actor.weight() >= rankSettings.weight();
    }

    /** Puede 'actor' cambiar a alguien con rango 'current' al rango 'next'? */
    public boolean canAssign(Role actor, Role current, Role next) {
        return actor != null && current != null && next != null
                && actor.weight() >= rankRoles.weight()
                && current.weight() < actor.weight()
                && next.weight() < actor.weight()
                && next != Role.LEADER
                && next != current;
    }

    // ------------------------------------------------------------------ utilidades

    private static String clean(String s) {
        return s == null ? "" : s.replace("\n", " ").replace("\r", " ").trim();
    }

    private Component validateDisplay(String display, Clan ignore) {
        String plain = ColorUtil.strip(display).trim();
        if (plain.isEmpty() || plain.length() > displayMax) {
            return msg.plain("display-invalid", "max", displayMax);
        }
        for (Clan c : clans.values()) {
            if (c != ignore && ColorUtil.strip(c.getDisplay()).trim().equalsIgnoreCase(plain)) {
                return msg.plain("display-taken");
            }
        }
        return null;
    }

    private void notifyClan(Clan clan, Component message, UUID... except) {
        Set<UUID> skip = new HashSet<>();
        Collections.addAll(skip, except);
        for (UUID u : clan.members().keySet()) {
            if (skip.contains(u)) continue;
            Player p = Bukkit.getPlayer(u);
            if (p != null) p.sendMessage(message);
        }
    }

    public void updateName(Player p) {
        Clan c = getClanOf(p.getUniqueId());
        if (c == null) return;
        Clan.Member m = c.member(p.getUniqueId());
        if (m != null && !m.name().equals(p.getName())) {
            m.setName(p.getName());
            changed();
        }
    }

    // ------------------------------------------------------------------ crear / disolver

    public Component createClan(Player p, String rawId, String rawDisplay) {
        UUID uuid = p.getUniqueId();
        if (getClanOf(uuid) != null) return msg.plain("already-in-clan");

        String id = clean(rawId).toLowerCase(Locale.ROOT);
        if (id.length() < idMin || id.length() > idMax || !ID_PATTERN.matcher(id).matches()) {
            return msg.plain("id-invalid", "min", idMin, "max", idMax);
        }
        if (reserved.contains(id)) return msg.plain("id-reserved");
        if (clans.containsKey(id)) return msg.plain("id-taken");

        String display = ColorUtil.normalize(clean(rawDisplay));
        Component err = validateDisplay(display, null);
        if (err != null) return err;

        long now = System.currentTimeMillis();
        Clan clan = new Clan(id, display, now);
        clan.members().put(uuid, new Clan.Member(uuid, p.getName(), Role.LEADER, now));
        clans.put(id, clan);
        playerClan.put(uuid, id);
        invites.remove(uuid);
        changed();
        return null;
    }

    public Component disband(Player actor) {
        Clan c = getClanOf(actor.getUniqueId());
        if (c == null) return msg.plain("not-in-clan");
        if (c.roleOf(actor.getUniqueId()) != Role.LEADER) return msg.plain("only-leader");
        removeClan(c, actor.getUniqueId());
        return null;
    }

    /** Disolucion por un administrador del servidor. */
    public void forceDisband(Clan c) {
        removeClan(c);
    }

    private void removeClan(Clan c, UUID... except) {
        notifyClan(c, msg.get("clan-disbanded", "clan", c.displayComponent()), except);
        for (UUID u : new ArrayList<>(c.members().keySet())) playerClan.remove(u);
        clans.remove(c.getId());
        for (Map<String, Invite> m : invites.values()) m.remove(c.getId());
        changed();
    }

    // ------------------------------------------------------------------ miembros

    public Component join(Player p, String clanId) {
        UUID uuid = p.getUniqueId();
        if (getClanOf(uuid) != null) return msg.plain("already-in-clan");
        Clan c = getClan(clanId);
        if (c == null) return msg.plain("clan-not-found");
        boolean invited = hasInvite(uuid, c.getId());
        if (!c.isOpen() && !invited) return msg.plain("not-open");
        if (c.size() >= maxMembers) return msg.plain("clan-full");

        c.members().put(uuid, new Clan.Member(uuid, p.getName(), Role.MEMBER, System.currentTimeMillis()));
        playerClan.put(uuid, c.getId());
        invites.remove(uuid);
        changed();
        notifyClan(c, msg.get("member-joined", "player", p.getName()), uuid);
        return null;
    }

    public Component leave(Player p) {
        UUID uuid = p.getUniqueId();
        Clan c = getClanOf(uuid);
        if (c == null) return msg.plain("not-in-clan");
        if (c.roleOf(uuid) == Role.LEADER) return msg.plain("leader-cannot-leave");
        c.members().remove(uuid);
        playerClan.remove(uuid);
        changed();
        notifyClan(c, msg.get("member-left", "player", p.getName()));
        return null;
    }

    public Component kick(Player actor, UUID target) {
        Clan c = getClanOf(actor.getUniqueId());
        if (c == null) return msg.plain("not-in-clan");
        Clan.Member tm = c.member(target);
        if (tm == null) return msg.plain("member-not-found");
        if (target.equals(actor.getUniqueId())) return msg.plain("cannot-self");
        if (!canKick(c.roleOf(actor.getUniqueId()), tm.role())) return msg.plain("no-permission-role");

        c.members().remove(target);
        playerClan.remove(target);
        changed();

        Player t = Bukkit.getPlayer(target);
        if (t != null) {
            t.sendMessage(msg.get("kicked-notify", "clan", c.displayComponent(), "player", actor.getName()));
        }
        notifyClan(c, msg.get("member-kicked", "player", tm.name(), "actor", actor.getName()), actor.getUniqueId());
        return null;
    }

    public Component setRole(Player actor, UUID target, Role next) {
        Clan c = getClanOf(actor.getUniqueId());
        if (c == null) return msg.plain("not-in-clan");
        Clan.Member tm = c.member(target);
        if (tm == null) return msg.plain("member-not-found");
        if (target.equals(actor.getUniqueId())) return msg.plain("cannot-self");
        if (!canAssign(c.roleOf(actor.getUniqueId()), tm.role(), next)) return msg.plain("no-permission-role");

        tm.setRole(next);
        changed();

        Player t = Bukkit.getPlayer(target);
        if (t != null) t.sendMessage(msg.get("role-changed-notify", "role", next.component()));
        notifyClan(c, msg.get("role-set", "player", tm.name(), "role", next.component()),
                actor.getUniqueId(), target);
        return null;
    }

    public Component transfer(Player actor, UUID target) {
        Clan c = getClanOf(actor.getUniqueId());
        if (c == null) return msg.plain("not-in-clan");
        if (c.roleOf(actor.getUniqueId()) != Role.LEADER) return msg.plain("only-leader");
        if (target.equals(actor.getUniqueId())) return msg.plain("cannot-self");
        Clan.Member tm = c.member(target);
        if (tm == null) return msg.plain("member-not-found");

        tm.setRole(Role.LEADER);
        c.member(actor.getUniqueId()).setRole(Role.CO_LEADER);
        changed();

        Player t = Bukkit.getPlayer(target);
        if (t != null) t.sendMessage(msg.get("throne-you"));
        notifyClan(c, msg.get("throne-transferred", "player", tm.name(), "actor", actor.getName()),
                actor.getUniqueId(), target);
        return null;
    }

    // ------------------------------------------------------------------ invitaciones

    private Map<String, Invite> activeInvites(UUID uuid) {
        Map<String, Invite> m = invites.get(uuid);
        if (m == null) return Collections.emptyMap();
        long now = System.currentTimeMillis();
        m.values().removeIf(i -> i.expiresAt() < now || !clans.containsKey(i.clanId()));
        if (m.isEmpty()) {
            invites.remove(uuid);
            return Collections.emptyMap();
        }
        return m;
    }

    public List<Invite> invitesFor(UUID uuid) {
        return new ArrayList<>(activeInvites(uuid).values());
    }

    public boolean hasInvite(UUID uuid, String clanId) {
        return clanId != null && activeInvites(uuid).containsKey(clanId.toLowerCase(Locale.ROOT));
    }

    public Component invite(Player actor, Player target) {
        Clan c = getClanOf(actor.getUniqueId());
        if (c == null) return msg.plain("not-in-clan");
        if (!canInvite(c.roleOf(actor.getUniqueId()))) return msg.plain("no-permission-role");
        if (target.getUniqueId().equals(actor.getUniqueId())) return msg.plain("invite-self");
        if (getClanOf(target.getUniqueId()) != null) return msg.plain("target-in-clan", "player", target.getName());
        if (c.size() >= maxMembers) return msg.plain("clan-full");
        if (activeInvites(target.getUniqueId()).containsKey(c.getId())) {
            return msg.plain("already-invited", "player", target.getName());
        }

        invites.computeIfAbsent(target.getUniqueId(), k -> new LinkedHashMap<>())
                .put(c.getId(), new Invite(c.getId(), actor.getUniqueId(), actor.getName(),
                        System.currentTimeMillis() + inviteExpireMs));

        target.sendMessage(msg.get("invite-received", "clan", c.displayComponent(), "player", actor.getName())
                .append(msg.plain("invite-click").clickEvent(ClickEvent.runCommand("/clan invites"))));
        return null;
    }

    public Component acceptInvite(Player p, String clanId) {
        if (!hasInvite(p.getUniqueId(), clanId)) return msg.plain("invite-none");
        return join(p, clanId);
    }

    public void denyInvite(Player p, String clanId) {
        Map<String, Invite> m = invites.get(p.getUniqueId());
        if (m != null && clanId != null) {
            m.remove(clanId.toLowerCase(Locale.ROOT));
            if (m.isEmpty()) invites.remove(p.getUniqueId());
        }
    }

    // ------------------------------------------------------------------ ajustes del clan

    public Component updateSettings(Player actor, String rawDisplay, String rawDesc, boolean open) {
        Clan c = getClanOf(actor.getUniqueId());
        if (c == null) return msg.plain("not-in-clan");
        if (!canEditSettings(c.roleOf(actor.getUniqueId()))) return msg.plain("no-permission-role");

        String display = ColorUtil.normalize(clean(rawDisplay));
        Component err = validateDisplay(display, c);
        if (err != null) return err;

        String desc = ColorUtil.normalize(clean(rawDesc));
        if (ColorUtil.strip(desc).length() > descMax) {
            return msg.plain("description-invalid", "max", descMax);
        }

        c.setDisplay(display);
        c.setDescription(desc);
        c.setOpen(open);
        changed();
        notifyClan(c, msg.get("settings-changed", "player", actor.getName()), actor.getUniqueId());
        return null;
    }
}
