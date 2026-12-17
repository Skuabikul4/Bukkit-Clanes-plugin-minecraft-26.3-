package com.skw.clanes;

import net.kyori.adventure.text.Component;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Mensajes configurables (messages.yml). Los placeholders se escriben {nombre}. */
public final class Messages {

    private final ClanesPlugin plugin;
    private YamlConfiguration cfg = new YamlConfiguration();

    public Messages(ClanesPlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        File file = new File(plugin.getDataFolder(), "messages.yml");
        YamlConfiguration loaded = YamlConfiguration.loadConfiguration(file);
        try (InputStream in = plugin.getResource("messages.yml")) {
            if (in != null) {
                loaded.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
            }
        } catch (Exception ignored) {
            // sin valores por defecto
        }
        this.cfg = loaded;
    }

    private String raw(String key) {
        String s = cfg.getString(key);
        return s == null ? "&c<" + key + ">" : s;
    }

    /** Mensaje sin prefijo (para menus). */
    public Component plain(String key, Object... kv) {
        return fill(ColorUtil.parse(raw(key)), kv);
    }

    /** Mensaje con prefijo (para el chat). */
    public Component get(String key, Object... kv) {
        return prefixed(plain(key, kv));
    }

    public Component prefixed(Component c) {
        return Component.empty().append(ColorUtil.parse(raw("prefix"))).append(c);
    }

    private Component fill(Component c, Object... kv) {
        for (int i = 0; i + 1 < kv.length; i += 2) {
            final String token = "{" + kv[i] + "}";
            final Component replacement = kv[i + 1] instanceof Component comp
                    ? comp
                    : Component.text(String.valueOf(kv[i + 1]));
            c = c.replaceText(b -> b.matchLiteral(token).replacement(replacement));
        }
        return c;
    }
}
