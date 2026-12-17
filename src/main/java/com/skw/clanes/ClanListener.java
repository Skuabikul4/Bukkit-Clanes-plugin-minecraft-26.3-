package com.skw.clanes;

import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public final class ClanListener implements Listener {

    private final ClanesPlugin plugin;
    private final ClanManager mgr;
    private final ClanMenus menus;
    private final Messages msg;

    public ClanListener(ClanesPlugin plugin, ClanManager mgr, ClanMenus menus, Messages msg) {
        this.plugin = plugin;
        this.mgr = mgr;
        this.menus = menus;
        this.msg = msg;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        mgr.updateName(p);

        if (mgr.getClanOf(p.getUniqueId()) == null && !mgr.invitesFor(p.getUniqueId()).isEmpty()) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline()) return;
                int n = mgr.invitesFor(p.getUniqueId()).size();
                if (n == 0) return;
                p.sendMessage(msg.get("invites-pending", "count", n)
                        .append(msg.plain("invite-click").clickEvent(ClickEvent.runCommand("/clan invites"))));
            }, 40L);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        menus.clear(e.getPlayer().getUniqueId());
    }
}
