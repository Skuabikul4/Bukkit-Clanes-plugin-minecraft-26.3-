package com.skw.clanes;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** /clan, /clanes, /clans y sus subcomandos (cada uno abre su menu). */
public final class ClanCommand implements TabExecutor {

    private static final List<String> SUBS = List.of(
            "create", "info", "members", "invite", "invites", "settings",
            "list", "join", "accept", "deny", "leave", "disband", "help");
    private static final List<String> ADMIN_SUBS = List.of("reload", "forcedisband");

    private final ClanesPlugin plugin;
    private final ClanManager mgr;
    private final ClanMenus menus;
    private final Messages msg;

    public ClanCommand(ClanesPlugin plugin, ClanManager mgr, ClanMenus menus, Messages msg) {
        this.plugin = plugin;
        this.mgr = mgr;
        this.menus = menus;
        this.msg = msg;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "";

        // ---- comandos de administracion (tambien desde consola)
        if (sub.equals("reload") || sub.equals("forcedisband")) {
            if (!sender.hasPermission("clanes.admin")) {
                sender.sendMessage(msg.get("no-permission"));
                return true;
            }
            if (sub.equals("reload")) {
                plugin.reloadAll();
                sender.sendMessage(msg.get("reloaded"));
            } else {
                Clan c = args.length > 1 ? mgr.getClan(args[1]) : null;
                if (c == null) {
                    sender.sendMessage(msg.get("clan-not-found"));
                } else {
                    Component name = c.displayComponent();
                    mgr.forceDisband(c);
                    sender.sendMessage(msg.get("force-disbanded", "clan", name));
                }
            }
            return true;
        }

        if (!(sender instanceof Player p)) {
            sender.sendMessage(msg.get("only-players"));
            return true;
        }
        if (!p.hasPermission("clanes.use")) {
            p.sendMessage(msg.get("no-permission"));
            return true;
        }

        if (args.length == 0) {
            menus.openMain(p);
            return true;
        }

        switch (sub) {
            case "create", "crear" -> {
                if (args.length >= 3) {
                    String disp = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
                    Component err = mgr.createClan(p, args[1], disp);
                    if (err != null) {
                        p.sendMessage(msg.prefixed(err));
                    } else {
                        Clan c = mgr.getClanOf(p.getUniqueId());
                        p.sendMessage(msg.get("clan-created", "clan", c.displayComponent()));
                        menus.openNav(p);
                    }
                } else if (mgr.getClanOf(p.getUniqueId()) != null) {
                    p.sendMessage(msg.get("already-in-clan"));
                    menus.openNav(p);
                } else {
                    menus.openCreate(p, args.length > 1 ? args[1] : "", "", null);
                }
            }
            case "info" -> {
                if (args.length > 1) {
                    menus.openClan(p, args[1], menus::openMain);
                } else {
                    Clan own = mgr.getClanOf(p.getUniqueId());
                    if (own == null) {
                        menus.openMain(p);
                    } else {
                        menus.openClan(p, own.getId(), menus::openNav);
                    }
                }
            }
            case "members", "miembros" -> menus.openMembers(p);
            case "invite", "invitar" -> {
                if (args.length > 1) {
                    Player target = Bukkit.getPlayerExact(args[1]);
                    Component err = target == null
                            ? msg.plain("player-offline", "player", args[1])
                            : mgr.invite(p, target);
                    p.sendMessage(err != null ? msg.prefixed(err) : msg.get("invite-sent", "player", target.getName()));
                } else {
                    menus.openInvite(p, "", null);
                }
            }
            case "invites", "invitaciones" -> menus.openInvites(p);
            case "settings", "ajustes" -> menus.openSettings(p, null, null, null, null);
            case "list", "lista" -> menus.openList(p, 0);
            case "join", "unirse" -> {
                if (args.length < 2) {
                    p.sendMessage(msg.get("usage-join"));
                } else {
                    Component err = mgr.join(p, args[1]);
                    if (err != null) {
                        p.sendMessage(msg.prefixed(err));
                    } else {
                        Clan c = mgr.getClanOf(p.getUniqueId());
                        p.sendMessage(msg.get("joined", "clan", c.displayComponent()));
                    }
                }
            }
            case "accept", "aceptar" -> {
                if (args.length < 2) {
                    menus.openInvites(p);
                } else {
                    Component err = mgr.acceptInvite(p, args[1]);
                    if (err != null) {
                        p.sendMessage(msg.prefixed(err));
                    } else {
                        Clan c = mgr.getClanOf(p.getUniqueId());
                        p.sendMessage(msg.get("joined", "clan", c.displayComponent()));
                    }
                }
            }
            case "deny", "rechazar" -> {
                if (args.length < 2) {
                    menus.openInvites(p);
                } else {
                    mgr.denyInvite(p, args[1]);
                    p.sendMessage(msg.get("invite-denied"));
                }
            }
            case "leave", "salir" -> menus.openLeave(p);
            case "disband", "disolver" -> menus.openDisband(p, null);
            case "help", "ayuda" -> sendHelp(p);
            default -> {
                p.sendMessage(msg.get("unknown-sub"));
                sendHelp(p);
            }
        }
        return true;
    }

    private void sendHelp(CommandSender s) {
        for (String key : List.of("help-title", "help-main", "help-create", "help-info", "help-members",
                "help-invite", "help-invites", "help-settings", "help-list", "help-join", "help-leave", "help-disband")) {
            s.sendMessage(msg.plain(key));
        }
        if (s.hasPermission("clanes.admin")) {
            s.sendMessage(msg.plain("help-admin"));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            String pre = args[0].toLowerCase(Locale.ROOT);
            for (String s : SUBS) if (s.startsWith(pre)) out.add(s);
            if (sender.hasPermission("clanes.admin")) {
                for (String s : ADMIN_SUBS) if (s.startsWith(pre)) out.add(s);
            }
            return out;
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            String pre = args[1].toLowerCase(Locale.ROOT);
            switch (sub) {
                case "info", "join", "unirse", "forcedisband" -> {
                    for (Clan c : mgr.allClans()) if (c.getId().startsWith(pre)) out.add(c.getId());
                }
                case "accept", "aceptar", "deny", "rechazar" -> {
                    if (sender instanceof Player p) {
                        for (ClanManager.Invite i : mgr.invitesFor(p.getUniqueId())) {
                            if (i.clanId().startsWith(pre)) out.add(i.clanId());
                        }
                    }
                }
                case "invite", "invitar" -> {
                    for (Player o : Bukkit.getOnlinePlayers()) {
                        if (o.getName().toLowerCase(Locale.ROOT).startsWith(pre)
                                && mgr.getClanOf(o.getUniqueId()) == null) {
                            out.add(o.getName());
                        }
                    }
                }
                default -> {
                }
            }
        }
        return out;
    }
}
