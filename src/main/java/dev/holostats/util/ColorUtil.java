package dev.holostats.util;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Color;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
public final class ColorUtil {
    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final Pattern LEGACY_HEX = Pattern.compile("[&§]#([0-9a-fA-F]{6})");
    private static final Pattern LEGACY_X_HEX = Pattern.compile("[&§]x([&§][0-9a-fA-F]){6}", Pattern.CASE_INSENSITIVE);
    private static final Pattern LEGACY_CODE = Pattern.compile("[&§]([0-9a-fk-orA-FK-OR])");
    private static final Pattern MINI_TAG = Pattern.compile("<[^>]+>");
    private static final Pattern HEAD_OR_SPRITE_TAG = Pattern.compile("<(head|sprite):[^>]+>", Pattern.CASE_INSENSITIVE);
    private static final DecimalFormat COMMA_INT = new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.US));
    private static final DecimalFormat DEC_2 = new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.US));
    private ColorUtil() {}
    public static int parseArgb(String raw, int fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        String s = raw.trim();
        if (s.startsWith("#")) s = s.substring(1);
        else if (s.startsWith("0x") || s.startsWith("0X")) s = s.substring(2);
        try {
            if (s.length() == 6) {
                return (int) (0xFF000000L | Long.parseLong(s, 16));
            } else if (s.length() == 8) {
                return (int) Long.parseLong(s, 16);
            }
            return Integer.parseInt(s);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    public static Color toBukkitColor(String hex, Color fallback) {
        int argb = parseArgb(hex, fallback != null ? (0xFF000000 | fallback.asRGB()) : 0xFFE62228);
        return Color.fromRGB((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF);
    }

    public static int withAlpha(int argb, float alphaMultiplier) {
        int origA = (argb >>> 24) & 0xFF;
        int newA = Math.max(0, Math.min(255, Math.round(origA * alphaMultiplier)));
        return (newA << 24) | (argb & 0x00FFFFFF);
    }

    public static String legacyToMiniMessage(String input) {
        if (input == null || input.isEmpty()) return "";
        String s = input;

        Matcher xm = LEGACY_X_HEX.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (xm.find()) {
            String raw = xm.group().replace("&", "").replace("§", "");
            String hex = raw.substring(1);
            xm.appendReplacement(sb, "<#" + hex + ">");
        }
        xm.appendTail(sb);
        s = sb.toString();

        s = LEGACY_HEX.matcher(s).replaceAll("<#$1>");

        Matcher cm = LEGACY_CODE.matcher(s);
        sb = new StringBuilder();
        while (cm.find()) {
            char c = Character.toLowerCase(cm.group(1).charAt(0));
            String tag = switch (c) {
                case '0' -> "<black>";
                case '1' -> "<dark_blue>";
                case '2' -> "<dark_green>";
                case '3' -> "<dark_aqua>";
                case '4' -> "<dark_red>";
                case '5' -> "<dark_purple>";
                case '6' -> "<gold>";
                case '7' -> "<gray>";
                case '8' -> "<dark_gray>";
                case '9' -> "<blue>";
                case 'a' -> "<green>";
                case 'b' -> "<aqua>";
                case 'c' -> "<red>";
                case 'd' -> "<light_purple>";
                case 'e' -> "<yellow>";
                case 'f' -> "<white>";
                case 'k' -> "<obfuscated>";
                case 'l' -> "<bold>";
                case 'm' -> "<strikethrough>";
                case 'n' -> "<underlined>";
                case 'o' -> "<italic>";
                case 'r' -> "<reset>";
                default -> "";
            };
            cm.appendReplacement(sb, Matcher.quoteReplacement(tag));
        }
        cm.appendTail(sb);
        return sb.toString();
    }

    public static Component parseMiniAndLegacy(String input) {
        if (input == null || input.isEmpty()) return Component.empty();
        String mm = legacyToMiniMessage(input);
        return MM.deserialize(mm).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    public static String stripInvisibleCodes(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String withIconPlaceholders = HEAD_OR_SPRITE_TAG.matcher(raw).replaceAll("██");
        String noMini = MINI_TAG.matcher(withIconPlaceholders).replaceAll("");
        String noX = LEGACY_X_HEX.matcher(noMini).replaceAll("");
        String noHex = LEGACY_HEX.matcher(noX).replaceAll("");
        return LEGACY_CODE.matcher(noHex).replaceAll("");
    }

    public static int measureVisiblePixelWidth(String raw) {
        String plain = stripInvisibleCodes(raw);
        int px = 0;
        for (int i = 0; i < plain.length(); i++) {
            char ch = plain.charAt(i);
            px += switch (ch) {
                case 'i', '!', '.', ',', ':', ';', '|', '\'' -> 2;
                case 'l', '`' -> 3;
                case ' ', 't', 'I', '[', ']', '"' -> 4;
                case 'f', 'k', '<', '>', '(', ')', '{', '}' -> 5;
                case '@', '~' -> 7;
                case '█' -> 5;
                default -> 6;
            };
        }
        return px;
    }

    public static float computeFittedScale(String raw, float preferredScale, float maxWidthBlocks) {
        int px = Math.max(1, measureVisiblePixelWidth(raw));
        float naturalBlocks = (px + 2) * 0.025f;
        float needed = naturalBlocks * preferredScale;
        if (needed <= maxWidthBlocks || maxWidthBlocks <= 0.05f) {
            return preferredScale;
        }
        return Math.max(0.25f, preferredScale * (maxWidthBlocks / needed));
    }

    public static String formatNumber(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return "0";
        double abs = Math.abs(value);
        if (abs >= 1_000_000_000.0) {
            return String.format(Locale.US, "%.1fB", value / 1_000_000_000.0);
        }
        if (abs >= 1_000_000.0) {
            return String.format(Locale.US, "%.1fM", value / 1_000_000.0);
        }
        if (abs >= 100_000.0) {
            return String.format(Locale.US, "%.1fk", value / 1_000.0);
        }
        if (Math.abs(value - Math.rint(value)) < 1e-6) {
            return COMMA_INT.format(Math.round(value));
        }
        return DEC_2.format(value);
    }

    public static String formatDurationSeconds(long totalSeconds) {
        if (totalSeconds <= 0) return "0m";
        long days = totalSeconds / 86400;
        long hours = (totalSeconds % 86400) / 3600;
        long mins = (totalSeconds % 3600) / 60;
        if (days > 0) {
            return days + "d " + hours + "h";
        }
        if (hours > 0) {
            return hours + "h " + mins + "m";
        }
        if (mins > 0) {
            return mins + "m";
        }
        return totalSeconds + "s";
    }

    public static String rankMedal(int rank) {
        return switch (rank) {
            case 1 -> "①";
            case 2 -> "②";
            case 3 -> "③";
            case 4 -> "④";
            case 5 -> "⑤";
            case 6 -> "⑥";
            case 7 -> "⑦";
            case 8 -> "⑧";
            case 9 -> "⑨";
            case 10 -> "⑩";
            default -> "#" + rank;
        };
    }
}
