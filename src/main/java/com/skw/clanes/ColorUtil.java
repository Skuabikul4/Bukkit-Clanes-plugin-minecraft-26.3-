package com.skw.clanes;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Convierte texto con codigos de color a Component.
 * Admite: &a &l ... (estilo Vault/Bukkit), &#RRGGBB, &x&R&R&G&G&B&B y #RRGGBB suelto.
 */
public final class ColorUtil {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();

    // &x&a&b&c&d&e&f
    private static final Pattern X_FORMAT = Pattern.compile("(?i)&x(?:&[0-9a-f]){6}");
    // #rrggbb suelto (que no vaya precedido de & ni de una letra/numero)
    private static final Pattern BARE_HEX = Pattern.compile("(?<![&\\w#])#([0-9a-fA-F]{6})(?![0-9a-fA-F])");

    // Para PlaceholderAPI: texto con codigos § (hex como §x§r§r§g§g§b§b)
    private static final LegacyComponentSerializer SECTION = LegacyComponentSerializer.builder()
            .character('\u00A7')
            .hexColors()
            .useUnusualXRepeatedCharacterHexFormat()
            .build();

    private ColorUtil() {
    }

    public static String toSection(String raw) {
        return SECTION.serialize(parse(raw));
    }

    public static String componentToSection(Component component) {
        return SECTION.serialize(component);
    }

    /** Deja todos los formatos de hex como &#rrggbb y cambia § por &. */
    public static String normalize(String input) {
        if (input == null || input.isEmpty()) return "";
        String s = input.replace('\u00A7', '&');

        Matcher m = X_FORMAT.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String digits = m.group().substring(2).replace("&", "");
            m.appendReplacement(sb, Matcher.quoteReplacement("&#" + digits));
        }
        m.appendTail(sb);
        s = sb.toString();

        return BARE_HEX.matcher(s).replaceAll("&#$1");
    }

    public static Component parse(String raw) {
        return LEGACY.deserialize(normalize(raw));
    }

    /** Texto visible, sin colores. */
    public static String strip(String raw) {
        return PlainTextComponentSerializer.plainText().serialize(parse(raw));
    }
}
