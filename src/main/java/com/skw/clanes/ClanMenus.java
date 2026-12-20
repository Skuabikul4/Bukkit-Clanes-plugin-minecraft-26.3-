package com.skw.clanes;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.identity.Identity;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Todos los menus del plugin. Usan los dialogos nativos de Paper (igual que SparkLogin):
 * cuadros de texto y botones, sin chat ni inventarios.
 */
public final class ClanMenus {

    private static final int W_WIDE = 260;
    private static final int W_HALF = 150;
    private static final int W_EXIT = 150;
    private static final int PAGE_SIZE = 8;
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(ZoneId.systemDefault());

    private final ClanesPlugin plugin;
    private final ClanManager mgr;
    private final Messages msg;

    /** Aviso corto que se muestra arriba del siguiente menu que se abra. */
    private final Map<UUID, Component> flash = new HashMap<>();

    public ClanMenus(ClanesPlugin plugin, ClanManager mgr, Messages msg) {
        this.plugin = plugin;
        this.mgr = mgr;
        this.msg = msg;
    }

    public void flash(Player p, Component c) {
        flash.put(p.getUniqueId(), c);
    }

    public void clear(UUID uuid) {
        flash.remove(uuid);
    }

    // =====================================================================
    //  Utilidades de bajo nivel
    // =====================================================================

    private static Component t(String s, NamedTextColor c) {
        return Component.text(s, c);
    }

    private static Component t(String s) {
        return Component.text(s);
    }

    private static ClickCallback.Options opts() {
        return ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(10)).build();
    }

    /** Los callbacks de los dialogos pueden llegar fuera del hilo principal. */
    private void sync(Runnable r) {
        if (Bukkit.isPrimaryThread()) {
            r.run();
        } else {
            Bukkit.getScheduler().runTask(plugin, r);
        }
    }

    /** Averigua que jugador hizo clic (el audience puede no ser directamente un Player). */
    private Player who(Audience audience) {
        if (audience instanceof Player p) return p;
        try {
            UUID id = audience.get(Identity.UUID).orElse(null);
            if (id != null) return Bukkit.getPlayer(id);
        } catch (Throwable ignored) {
            // sin identidad
        }
        return null;
    }

    /** Ejecuta la accion de un boton con el jugador resuelto; los errores se registran y se avisan, nunca se tragan. */
    private void run(Audience audience, Consumer<Player> task) {
        final Player p = who(audience);
        if (p == null) {
            plugin.getLogger().warning("Clic de menu ignorado: no se pudo identificar al jugador (audience = "
                    + (audience == null ? "null" : audience.getClass().getName()) + ")");
            return;
        }
        sync(() -> {
            if (!p.isOnline()) return;
            try {
                task.accept(p);
            } catch (Throwable ex) {
                plugin.getLogger().log(Level.SEVERE, "Error al procesar un menu de clanes (jugador " + p.getName() + ")", ex);
                p.sendMessage(msg.get("menu-error"));
            }
        });
    }

    private ActionButton btn(Component label, Component tooltip, int width, Consumer<Player> click) {
        return ActionButton.create(label, tooltip, width,
                DialogAction.customClick((view, audience) -> run(audience, click), opts()));
    }

    private ActionButton formBtn(Component label, Component tooltip, int width,
                                 BiConsumer<Player, DialogResponseView> click) {
        return ActionButton.create(label, tooltip, width,
                DialogAction.customClick((view, audience) -> run(audience, p -> click.accept(p, view)), opts()));
    }

    private static String txt(DialogResponseView view, String key) {
        String s = view.getText(key);
        return s == null ? "" : s.trim();
    }

    private List<DialogBody> body(Player p, List<Component> lines) {
        List<DialogBody> out = new ArrayList<>();
        Component fl = flash.remove(p.getUniqueId());
        if (fl != null) out.add(DialogBody.plainMessage(fl));
        for (Component l : lines) out.add(DialogBody.plainMessage(l));
        return out;
    }

    /** Dialogo generico: texto + (cuadros) + botones + "Cerrar". Esc siempre cierra. */
    private void show(Player p, Component title, List<Component> lines, List<DialogInput> inputs,
                      List<ActionButton> buttons, int columns) {
        DialogBase base = DialogBase.builder(title)
                .canCloseWithEscape(true)
                .body(body(p, lines))
                .inputs(inputs)
                .build();
        ActionButton close = ActionButton.create(t("Cerrar", NamedTextColor.GRAY), null, W_EXIT, null);
        DialogType type = buttons.isEmpty()
                ? DialogType.notice(close)
                : DialogType.multiAction(buttons, close, Math.max(1, columns));
        Dialog dialog = Dialog.create(b -> b.empty().base(base).type(type));
        p.showDialog(dialog);
    }

    private void openConfirm(Player p, Component title, List<Component> lines, Component yesLabel,
                             Consumer<Player> yes, Consumer<Player> no) {
        ActionButton y = btn(yesLabel, null, W_HALF, yes);
        ActionButton n = btn(t("Cancelar", NamedTextColor.GRAY), null, W_HALF, no);
        DialogBase base = DialogBase.builder(title)
                .canCloseWithEscape(true)
                .body(body(p, lines))
                .build();
        Dialog dialog = Dialog.create(b -> b.empty().base(base).type(DialogType.confirmation(y, n)));
        p.showDialog(dialog);
    }

    private Clan ownOrBounce(Player p) {
        Clan c = mgr.getClanOf(p.getUniqueId());
        if (c == null) {
            flash(p, msg.plain("not-in-clan"));
            openJoin(p);
        }
        return c;
    }

    private static int online(Clan c) {
        int n = 0;
        for (UUID u : c.members().keySet()) {
            if (Bukkit.getPlayer(u) != null) n++;
        }
        return n;
    }

    private static String namesOf(Clan c, Role role) {
        List<String> names = new ArrayList<>();
        for (Clan.Member m : c.members().values()) {
            if (m.role() == role) names.add(m.name());
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return String.join(", ", names);
    }

    private Component membersLine(Clan c) {
        return t("Miembros: ", NamedTextColor.GRAY)
                .append(t(c.size() + "/" + mgr.maxMembers() + " (" + online(c) + " en línea)", NamedTextColor.WHITE));
    }

    // =====================================================================
    //  Entrada principal
    // =====================================================================

    /** /clan: sin clan -> invitaciones y lista para unirte; con clan -> menu de navegacion. */
    public void openMain(Player p) {
        Clan c = mgr.getClanOf(p.getUniqueId());
        if (c == null) {
            openJoin(p);
        } else {
            openNav(p);
        }
    }

    // =====================================================================
    //  Sin clan: invitaciones + lista de clanes
    // =====================================================================

    public void openJoin(Player p) {
        List<ClanManager.Invite> list = mgr.invitesFor(p.getUniqueId());

        List<Component> lines = new ArrayList<>();
        lines.add(t("Todavía no perteneces a ningún clan.", NamedTextColor.GRAY));
        lines.add(t("Acepta una invitación o únete a un clan abierto desde la lista.", NamedTextColor.GRAY));
        lines.add(t("Para crear tu propio clan usa /clan create", NamedTextColor.DARK_GRAY));
        lines.add(list.isEmpty()
                ? t("No tienes invitaciones pendientes.", NamedTextColor.DARK_GRAY)
                : t("Invitaciones pendientes: " + list.size(), NamedTextColor.YELLOW));

        List<ActionButton> buttons = new ArrayList<>();
        for (ClanManager.Invite inv : list) {
            Clan c = mgr.getClan(inv.clanId());
            if (c == null) continue;
            Component label = Component.empty()
                    .append(t("✉ ", NamedTextColor.YELLOW))
                    .append(c.displayComponent())
                    .append(t(" · de " + inv.inviterName(), NamedTextColor.GRAY));
            final String id = c.getId();
            buttons.add(btn(label, t("Ver la invitación"), W_WIDE, pl -> openInviteDetail(pl, id)));
        }
        buttons.add(btn(t("Lista de clanes", NamedTextColor.AQUA), t("Mira todos los clanes y únete a uno abierto"),
                W_WIDE, pl -> openList(pl, 0)));

        show(p, t("Unirse a un clan", NamedTextColor.AQUA), lines, List.of(), buttons, 1);
    }

    // =====================================================================
    //  Crear clan
    // =====================================================================

    public void openCreate(Player p, String idVal, String dispVal, Component error) {
        List<Component> lines = new ArrayList<>();
        lines.add(t("Crea tu propio clan", NamedTextColor.GOLD));
        lines.add(t("Identificador: se usa internamente y en comandos (letras, números y _, de "
                + mgr.idMin() + " a " + mgr.idMax() + " caracteres). No se puede cambiar después.", NamedTextColor.GRAY));
        lines.add(t("Nombre visual: es el que verán todos. Admite colores &a, &l... y RGB &#RRGGBB.",
                NamedTextColor.GRAY));
        if (error != null) lines.add(error.colorIfAbsent(NamedTextColor.RED));
        if (!dispVal.isBlank()) {
            lines.add(t("Vista previa: ", NamedTextColor.GRAY).append(ColorUtil.parse(dispVal)));
        }

        List<DialogInput> inputs = List.of(
                DialogInput.text("id", W_WIDE, t("Identificador"), true, idVal, mgr.idMax(), null),
                DialogInput.text("display", W_WIDE, t("Nombre visual"), true, dispVal, 120, null));

        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(formBtn(t("Crear clan", NamedTextColor.GREEN), t("Crea el clan con estos datos"), W_HALF,
                (pl, v) -> {
                    String id = txt(v, "id");
                    String disp = txt(v, "display");
                    Component err = mgr.createClan(pl, id, disp);
                    if (err != null) {
                        openCreate(pl, id, disp, err);
                        return;
                    }
                    Clan nc = mgr.getClanOf(pl.getUniqueId());
                    flash(pl, msg.plain("clan-created", "clan", nc.displayComponent()));
                    openNav(pl);
                }));
        buttons.add(formBtn(t("Vista previa", NamedTextColor.AQUA), t("Mira cómo se verá el nombre"), W_HALF,
                (pl, v) -> openCreate(pl, txt(v, "id"), txt(v, "display"), null)));
        buttons.add(btn(t("« Volver"), null, W_HALF, this::openMain));

        show(p, t("Crear clan", NamedTextColor.AQUA), lines, inputs, buttons, 2);
    }

    // =====================================================================
    //  Menu de navegacion (ya tienes clan)
    // =====================================================================

    public void openNav(Player p) {
        Clan c = ownOrBounce(p);
        if (c == null) return;
        Role role = c.roleOf(p.getUniqueId());

        List<Component> lines = new ArrayList<>();
        lines.add(t("Clan: ", NamedTextColor.GRAY).append(c.displayComponent()));
        lines.add(t("ID: ", NamedTextColor.GRAY).append(t(c.getId(), NamedTextColor.WHITE))
                .append(t("   Tu rango: ", NamedTextColor.GRAY)).append(role.component()));
        lines.add(membersLine(c));
        if (!c.getDescription().isBlank()) {
            lines.add(ColorUtil.parse("&8» &7" + c.getDescription()));
        }

        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(btn(t("Información"), null, W_HALF,
                pl -> openClan(pl, c.getId(), this::openNav)));
        buttons.add(btn(t("Miembros"), t("Gestiona a los miembros del clan"), W_HALF, this::openMembers));
        if (mgr.canInvite(role)) {
            buttons.add(btn(t("Invitar jugadores", NamedTextColor.GREEN), null, W_HALF, pl -> openInvite(pl, "", null)));
        }
        if (mgr.canEditSettings(role)) {
            buttons.add(btn(t("Ajustes del clan"), t("Nombre visual, descripción y tipo"), W_HALF,
                    pl -> openSettings(pl, null, null, null, null)));
        }
        buttons.add(btn(t("Lista de clanes"), null, W_HALF, pl -> openList(pl, 0)));
        if (role == Role.LEADER) {
            buttons.add(btn(t("Disolver clan", NamedTextColor.RED), null, W_HALF, pl -> openDisband(pl, null)));
        } else {
            buttons.add(btn(t("Salir del clan", NamedTextColor.RED), null, W_HALF, this::openLeave));
        }

        show(p, t("Clan", NamedTextColor.AQUA), lines, List.of(), buttons, 2);
    }

    // =====================================================================
    //  Informacion de un clan (propio o ajeno)
    // =====================================================================

    public void openClan(Player p, String clanId, Consumer<Player> back) {
        Clan c = mgr.getClan(clanId);
        if (c == null) {
            flash(p, msg.plain("clan-not-found"));
            back.accept(p);
            return;
        }
        Clan.Member leader = c.leader();

        List<Component> lines = new ArrayList<>();
        lines.add(t("Clan: ", NamedTextColor.GRAY).append(c.displayComponent()));
        lines.add(t("ID: ", NamedTextColor.GRAY).append(t(c.getId(), NamedTextColor.WHITE)));
        if (!c.getDescription().isBlank()) {
            lines.add(ColorUtil.parse("&8» &7" + c.getDescription()));
        }
        if (leader != null) {
            lines.add(t("Líder: ", NamedTextColor.GRAY).append(t(leader.name(), NamedTextColor.GOLD)));
        }
        lines.add(membersLine(c));
        lines.add(t("Tipo: ", NamedTextColor.GRAY).append(c.isOpen()
                ? t("abierto (cualquiera puede unirse)", NamedTextColor.GREEN)
                : t("solo con invitación", NamedTextColor.YELLOW)));
        lines.add(t("Creado el: ", NamedTextColor.GRAY).append(t(DATE.format(java.time.Instant.ofEpochMilli(c.getCreated())),
                NamedTextColor.WHITE)));
        for (Role r : new Role[]{Role.CO_LEADER, Role.ADMIN, Role.MOD}) {
            String names = namesOf(c, r);
            if (!names.isEmpty()) {
                lines.add(r.component().append(t(": ", NamedTextColor.GRAY)).append(t(names, NamedTextColor.WHITE)));
            }
        }

        List<ActionButton> buttons = new ArrayList<>();
        boolean free = mgr.getClanOf(p.getUniqueId()) == null;
        final String id = c.getId();
        if (free && mgr.hasInvite(p.getUniqueId(), id)) {
            buttons.add(btn(t("Aceptar invitación", NamedTextColor.GREEN), null, W_WIDE, pl -> joinFlow(pl, id, back)));
        } else if (free && c.isOpen()) {
            buttons.add(btn(t("Unirse al clan", NamedTextColor.GREEN), null, W_WIDE, pl -> joinFlow(pl, id, back)));
        }
        buttons.add(btn(t("« Volver"), null, W_WIDE, back));

        show(p, t("Información del clan", NamedTextColor.AQUA), lines, List.of(), buttons, 1);
    }

    private void joinFlow(Player pl, String clanId, Consumer<Player> back) {
        Component err = mgr.join(pl, clanId);
        if (err != null) {
            flash(pl, err);
            openClan(pl, clanId, back);
            return;
        }
        Clan nc = mgr.getClanOf(pl.getUniqueId());
        flash(pl, msg.plain("joined", "clan", nc.displayComponent()));
        openNav(pl);
    }

    // =====================================================================
    //  Miembros
    // =====================================================================

    public void openMembers(Player p) {
        Clan c = ownOrBounce(p);
        if (c == null) return;
        Role mine = c.roleOf(p.getUniqueId());

        List<Component> lines = new ArrayList<>();
        lines.add(t("Miembros de ", NamedTextColor.GRAY).append(c.displayComponent())
                .append(t(" (" + c.size() + "/" + mgr.maxMembers() + ")", NamedTextColor.GRAY)));
        lines.add(t("Pulsa un miembro para ver o gestionar sus opciones.", NamedTextColor.DARK_GRAY));

        List<Clan.Member> list = new ArrayList<>(c.members().values());
        list.sort(Comparator.comparingInt((Clan.Member m) -> -m.role().weight())
                .thenComparing(m -> m.name().toLowerCase(Locale.ROOT)));

        List<ActionButton> buttons = new ArrayList<>();
        for (Clan.Member m : list) {
            boolean on = Bukkit.getPlayer(m.uuid()) != null;
            Component label = Component.empty()
                    .append(t(on ? "● " : "○ ", on ? NamedTextColor.GREEN : NamedTextColor.DARK_GRAY))
                    .append(t(m.name(), m.role().color()))
                    .append(t(" · " + m.role().label(), NamedTextColor.GRAY));
            final UUID target = m.uuid();
            buttons.add(btn(label, t(on ? "En línea" : "Desconectado"), W_WIDE, pl -> openMember(pl, target)));
        }
        if (mgr.canInvite(mine)) {
            buttons.add(btn(t("+ Invitar jugador", NamedTextColor.GREEN), null, W_WIDE, pl -> openInvite(pl, "", null)));
        }
        buttons.add(btn(t("« Volver"), null, W_WIDE, this::openNav));

        show(p, t("Miembros", NamedTextColor.AQUA), lines, List.of(), buttons, 1);
    }

    public void openMember(Player p, UUID target) {
        Clan c = ownOrBounce(p);
        if (c == null) return;
        Clan.Member tm = c.member(target);
        if (tm == null) {
            flash(p, msg.plain("member-not-found"));
            openMembers(p);
            return;
        }
        Role mine = c.roleOf(p.getUniqueId());
        boolean self = target.equals(p.getUniqueId());
        boolean on = Bukkit.getPlayer(target) != null;

        List<Component> lines = new ArrayList<>();
        lines.add(t("Jugador: ", NamedTextColor.GRAY).append(t(tm.name(), NamedTextColor.WHITE))
                .append(self ? t(" (tú)", NamedTextColor.DARK_GRAY) : Component.empty()));
        lines.add(t("Rango: ", NamedTextColor.GRAY).append(tm.role().component()));
        lines.add(t("En el clan desde: ", NamedTextColor.GRAY).append(t(
                DATE.format(java.time.Instant.ofEpochMilli(tm.joined())), NamedTextColor.WHITE)));
        lines.add(t("Estado: ", NamedTextColor.GRAY).append(on
                ? t("en línea", NamedTextColor.GREEN) : t("desconectado", NamedTextColor.DARK_GRAY)));

        List<ActionButton> buttons = new ArrayList<>();
        if (!self) {
            for (Role r : new Role[]{Role.MEMBER, Role.MOD, Role.ADMIN, Role.CO_LEADER}) {
                if (!mgr.canAssign(mine, tm.role(), r)) continue;
                boolean up = r.weight() > tm.role().weight();
                Component label = t((up ? "Ascender a " : "Degradar a ") + r.label(), up ? NamedTextColor.GREEN : NamedTextColor.YELLOW);
                buttons.add(btn(label, null, W_WIDE, pl -> {
                    Component err = mgr.setRole(pl, target, r);
                    flash(pl, err != null ? err : msg.plain("role-set", "player", tm.name(), "role", r.component()));
                    openMember(pl, target);
                }));
            }
            if (mgr.canKick(mine, tm.role())) {
                buttons.add(btn(t("Expulsar del clan", NamedTextColor.RED), null, W_WIDE, pl -> openConfirm(pl,
                        t("Expulsar", NamedTextColor.RED),
                        List.of(t("¿Seguro que quieres expulsar a " + tm.name() + " del clan?", NamedTextColor.GRAY)),
                        t("Sí, expulsar", NamedTextColor.RED),
                        pl2 -> {
                            Component err = mgr.kick(pl2, target);
                            flash(pl2, err != null ? err : msg.plain("member-kicked", "player", tm.name(), "actor", pl2.getName()));
                            openMembers(pl2);
                        },
                        pl2 -> openMember(pl2, target))));
            }
            if (mine == Role.LEADER) {
                buttons.add(btn(t("Transferir el trono", NamedTextColor.GOLD), null, W_WIDE, pl -> openConfirm(pl,
                        t("Transferir el trono", NamedTextColor.GOLD),
                        List.of(t("Vas a convertir a " + tm.name() + " en el nuevo líder del clan. "
                                + "Tú pasarás a ser Co-líder. Esta acción no se puede deshacer por tu cuenta.", NamedTextColor.GRAY)),
                        t("Sí, transferir", NamedTextColor.GOLD),
                        pl2 -> {
                            Component err = mgr.transfer(pl2, target);
                            flash(pl2, err != null ? err : msg.plain("throne-transferred", "player", tm.name(), "actor", pl2.getName()));
                            openNav(pl2);
                        },
                        pl2 -> openMember(pl2, target))));
            }
        }
        buttons.add(btn(t("« Volver"), null, W_WIDE, this::openMembers));

        show(p, t(tm.name(), tm.role().color()), lines, List.of(), buttons, 1);
    }

    // =====================================================================
    //  Invitar
    // =====================================================================

    public void openInvite(Player p, String pref, Component error) {
        Clan c = ownOrBounce(p);
        if (c == null) return;
        if (!mgr.canInvite(c.roleOf(p.getUniqueId()))) {
            flash(p, msg.plain("no-permission-role"));
            openNav(p);
            return;
        }

        List<Component> lines = new ArrayList<>();
        lines.add(t("Invita a un jugador conectado escribiendo su nombre, o elígelo de la lista.", NamedTextColor.GRAY));
        if (error != null) lines.add(error.colorIfAbsent(NamedTextColor.RED));

        List<DialogInput> inputs = List.of(
                DialogInput.text("player", W_WIDE, t("Nombre del jugador"), true, pref, 16, null));

        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(formBtn(t("Enviar invitación", NamedTextColor.GREEN), null, W_WIDE, (pl, v) -> {
            String name = txt(v, "player");
            Player target = Bukkit.getPlayerExact(name);
            Component err = target == null ? msg.plain("player-offline", "player", name) : mgr.invite(pl, target);
            if (err != null) {
                openInvite(pl, name, err);
                return;
            }
            flash(pl, msg.plain("invite-sent", "player", target.getName()));
            openInvite(pl, "", null);
        }));

        List<Player> candidates = new ArrayList<>();
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (!o.getUniqueId().equals(p.getUniqueId()) && mgr.getClanOf(o.getUniqueId()) == null) candidates.add(o);
        }
        candidates.sort(Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER));
        int shown = 0;
        for (Player o : candidates) {
            if (shown++ >= 10) break;
            final String name = o.getName();
            buttons.add(btn(t("+ " + name), t("Invitar a " + name), W_WIDE, pl -> {
                Player target = Bukkit.getPlayerExact(name);
                Component err = target == null ? msg.plain("player-offline", "player", name) : mgr.invite(pl, target);
                flash(pl, err != null ? err : msg.plain("invite-sent", "player", name));
                openInvite(pl, "", null);
            }));
        }
        buttons.add(btn(t("« Volver"), null, W_WIDE, this::openNav));

        show(p, t("Invitar jugadores", NamedTextColor.AQUA), lines, inputs, buttons, 1);
    }

    // =====================================================================
    //  Invitaciones recibidas
    // =====================================================================

    public void openInvites(Player p) {
        List<ClanManager.Invite> list = mgr.invitesFor(p.getUniqueId());

        List<Component> lines = new ArrayList<>();
        lines.add(list.isEmpty()
                ? t("No tienes invitaciones pendientes.", NamedTextColor.GRAY)
                : t("Tienes " + list.size() + " invitación(es) pendiente(s):", NamedTextColor.GRAY));

        List<ActionButton> buttons = new ArrayList<>();
        for (ClanManager.Invite inv : list) {
            Clan c = mgr.getClan(inv.clanId());
            if (c == null) continue;
            Component label = Component.empty().append(c.displayComponent())
                    .append(t(" · de " + inv.inviterName(), NamedTextColor.GRAY));
            final String id = c.getId();
            buttons.add(btn(label, null, W_WIDE, pl -> openInviteDetail(pl, id)));
        }
        buttons.add(btn(t("« Volver"), null, W_WIDE, this::openMain));

        show(p, t("Invitaciones", NamedTextColor.AQUA), lines, List.of(), buttons, 1);
    }

    private void openInviteDetail(Player p, String clanId) {
        Clan c = mgr.getClan(clanId);
        if (c == null || !mgr.hasInvite(p.getUniqueId(), clanId)) {
            flash(p, msg.plain("invite-none"));
            openInvites(p);
            return;
        }
        List<Component> lines = new ArrayList<>();
        lines.add(t("Te invitaron al clan ", NamedTextColor.GRAY).append(c.displayComponent()));
        if (!c.getDescription().isBlank()) lines.add(ColorUtil.parse("&8» &7" + c.getDescription()));
        lines.add(membersLine(c));

        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(btn(t("Aceptar", NamedTextColor.GREEN), null, W_HALF, pl -> {
            Component err = mgr.acceptInvite(pl, clanId);
            if (err != null) {
                flash(pl, err);
                openInvites(pl);
                return;
            }
            Clan nc = mgr.getClanOf(pl.getUniqueId());
            flash(pl, msg.plain("joined", "clan", nc.displayComponent()));
            openNav(pl);
        }));
        buttons.add(btn(t("Rechazar", NamedTextColor.RED), null, W_HALF, pl -> {
            mgr.denyInvite(pl, clanId);
            flash(pl, msg.plain("invite-denied"));
            openInvites(pl);
        }));
        buttons.add(btn(t("Ver clan"), null, W_HALF, pl -> openClan(pl, clanId, pl2 -> openInviteDetail(pl2, clanId))));
        buttons.add(btn(t("« Volver"), null, W_HALF, this::openInvites));

        show(p, t("Invitación", NamedTextColor.AQUA), lines, List.of(), buttons, 2);
    }

    // =====================================================================
    //  Lista de clanes
    // =====================================================================

    public void openList(Player p, int page) {
        List<Clan> all = mgr.allClans();
        int pages = Math.max(1, (all.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int pg = Math.max(0, Math.min(page, pages - 1));

        List<Component> lines = new ArrayList<>();
        lines.add(t("Clanes del servidor: " + all.size() + "   (página " + (pg + 1) + "/" + pages + ")", NamedTextColor.GRAY));
        if (all.isEmpty()) lines.add(t("Todavía no hay ningún clan.", NamedTextColor.DARK_GRAY));

        List<ActionButton> buttons = new ArrayList<>();
        int from = pg * PAGE_SIZE;
        int to = Math.min(all.size(), from + PAGE_SIZE);
        for (int i = from; i < to; i++) {
            Clan c = all.get(i);
            Component label = Component.empty().append(c.displayComponent())
                    .append(t(" · " + c.size() + " miembro" + (c.size() == 1 ? "" : "s"), NamedTextColor.GRAY));
            final String id = c.getId();
            final int current = pg;
            buttons.add(btn(label, c.getDescription().isBlank() ? null : ColorUtil.parse(c.getDescription()), W_WIDE,
                    pl -> openClan(pl, id, pl2 -> openList(pl2, current))));
        }
        if (pg > 0) {
            final int prev = pg - 1;
            buttons.add(btn(t("« Página anterior"), null, W_WIDE, pl -> openList(pl, prev)));
        }
        if (pg < pages - 1) {
            final int next = pg + 1;
            buttons.add(btn(t("Página siguiente »"), null, W_WIDE, pl -> openList(pl, next)));
        }
        buttons.add(btn(t("« Volver"), null, W_WIDE, this::openMain));

        show(p, t("Lista de clanes", NamedTextColor.AQUA), lines, List.of(), buttons, 1);
    }

    // =====================================================================
    //  Ajustes del clan
    // =====================================================================

    public void openSettings(Player p, String disp, String desc, Boolean open, Component error) {
        Clan c = ownOrBounce(p);
        if (c == null) return;
        if (!mgr.canEditSettings(c.roleOf(p.getUniqueId()))) {
            flash(p, msg.plain("no-permission-role"));
            openNav(p);
            return;
        }
        String d0 = disp != null ? disp : c.getDisplay();
        String s0 = desc != null ? desc : c.getDescription();
        boolean o0 = open != null ? open : c.isOpen();

        List<Component> lines = new ArrayList<>();
        lines.add(t("ID del clan: ", NamedTextColor.GRAY).append(t(c.getId(), NamedTextColor.WHITE))
                .append(t(" (no se puede cambiar)", NamedTextColor.DARK_GRAY)));
        lines.add(t("Colores: &a, &l... y RGB &#RRGGBB.", NamedTextColor.GRAY));
        if (error != null) lines.add(error.colorIfAbsent(NamedTextColor.RED));
        lines.add(t("Vista previa: ", NamedTextColor.GRAY).append(ColorUtil.parse(d0)));

        List<DialogInput> inputs = List.of(
                DialogInput.text("display", W_WIDE, t("Nombre visual"), true, d0, 120, null),
                DialogInput.text("desc", W_WIDE, t("Descripción"), true, s0, 160, null),
                DialogInput.bool("open", t("Clan abierto (cualquiera puede unirse)"), o0, "true", "false"));

        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(formBtn(t("Guardar", NamedTextColor.GREEN), null, W_HALF, (pl, v) -> {
            String nd = txt(v, "display");
            String ns = txt(v, "desc");
            boolean no = Boolean.TRUE.equals(v.getBoolean("open"));
            Component err = mgr.updateSettings(pl, nd, ns, no);
            if (err != null) {
                openSettings(pl, nd, ns, no, err);
                return;
            }
            flash(pl, msg.plain("settings-saved"));
            openNav(pl);
        }));
        buttons.add(formBtn(t("Vista previa", NamedTextColor.AQUA), null, W_HALF, (pl, v) ->
                openSettings(pl, txt(v, "display"), txt(v, "desc"), Boolean.TRUE.equals(v.getBoolean("open")), null)));
        buttons.add(btn(t("« Volver"), null, W_HALF, this::openNav));

        show(p, t("Ajustes del clan", NamedTextColor.AQUA), lines, inputs, buttons, 2);
    }

    // =====================================================================
    //  Salir / disolver
    // =====================================================================

    public void openLeave(Player p) {
        Clan c = ownOrBounce(p);
        if (c == null) return;
        if (c.roleOf(p.getUniqueId()) == Role.LEADER) {
            flash(p, msg.plain("leader-cannot-leave"));
            openNav(p);
            return;
        }
        openConfirm(p, t("Salir del clan", NamedTextColor.RED),
                List.of(t("¿Seguro que quieres salir del clan ", NamedTextColor.GRAY)
                        .append(c.displayComponent()).append(t("?", NamedTextColor.GRAY))),
                t("Sí, salir", NamedTextColor.RED),
                pl -> {
                    Component err = mgr.leave(pl);
                    if (err != null) {
                        flash(pl, err);
                        openNav(pl);
                        return;
                    }
                    flash(pl, msg.plain("left", "clan", c.displayComponent()));
                    openMain(pl);
                },
                this::openNav);
    }

    public void openDisband(Player p, Component error) {
        Clan c = ownOrBounce(p);
        if (c == null) return;
        if (c.roleOf(p.getUniqueId()) != Role.LEADER) {
            flash(p, msg.plain("only-leader"));
            openNav(p);
            return;
        }
        List<Component> lines = new ArrayList<>();
        lines.add(t("Vas a disolver el clan ", NamedTextColor.RED).append(c.displayComponent())
                .append(t(". Se expulsará a todos los miembros y no se puede deshacer.", NamedTextColor.RED)));
        lines.add(t("Para confirmar, escribe el identificador del clan: ", NamedTextColor.GRAY)
                .append(t(c.getId(), NamedTextColor.WHITE)));
        if (error != null) lines.add(error.colorIfAbsent(NamedTextColor.RED));

        List<DialogInput> inputs = List.of(
                DialogInput.text("confirm", W_WIDE, t("Identificador del clan"), true, "", 32, null));

        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(formBtn(t("Disolver clan", NamedTextColor.RED), null, W_HALF, (pl, v) -> {
            Clan cur = mgr.getClanOf(pl.getUniqueId());
            if (cur == null) {
                openMain(pl);
                return;
            }
            if (!txt(v, "confirm").equalsIgnoreCase(cur.getId())) {
                openDisband(pl, msg.plain("disband-mismatch"));
                return;
            }
            Component disp = cur.displayComponent();
            Component err = mgr.disband(pl);
            if (err != null) {
                flash(pl, err);
                openNav(pl);
                return;
            }
            flash(pl, msg.plain("clan-disbanded-you", "clan", disp));
            openMain(pl);
        }));
        buttons.add(btn(t("Cancelar"), null, W_HALF, this::openNav));

        show(p, t("Disolver clan", NamedTextColor.RED), lines, inputs, buttons, 2);
    }
}
