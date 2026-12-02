package com.localskin;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.render.entity.model.LoadedEntityModels;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.util.DefaultSkinHelper;
import net.minecraft.entity.player.PlayerSkinType;
import net.minecraft.entity.player.SkinTextures;
import net.minecraft.util.AssetInfo;
import net.minecraft.util.Identifier;
import net.minecraft.util.WorldSavePath;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Everything is local: skins are PNG files in config/localskin/skins, choices are saved in
 * config/localskin/profiles.json. No network access of any kind.
 */
public final class LocalSkinManager {
    public static final String MOD_ID = "localskin";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /* ---------------------------------------------------------------- data */

    public enum ModelMode {
        AUTO("auto", "Auto"),
        CLASSIC("classic", "Classic"),
        SLIM("slim", "Slim");

        public final String id;
        public final String label;

        ModelMode(String id, String label) {
            this.id = id;
            this.label = label;
        }

        public ModelMode next() {
            return values()[(ordinal() + 1) % values().length];
        }

        public static ModelMode parse(String s) {
            if (s != null) {
                for (ModelMode m : values()) {
                    if (m.id.equalsIgnoreCase(s)) return m;
                }
            }
            return AUTO;
        }
    }

    /** One chosen skin. file == "" means "explicitly use the vanilla skin". */
    public static final class Entry {
        public String file = "";
        public String model = "auto";

        public Entry() {
        }

        public Entry(String file, ModelMode mode) {
            this.file = file;
            this.model = mode.id;
        }
    }

    private static final class Data {
        public Entry defaultSkin;
        public Map<String, Entry> worlds = new LinkedHashMap<>();
    }

    private record Loaded(long modified, long size, Identifier id, boolean slim) {
    }

    private static Data data = new Data();
    private static final Map<String, Loaded> LOADED = new HashMap<>();

    private static String worldKey;      // null while on a menu (no world joined)
    private static String worldLabel = "";
    private static boolean activeValid;
    private static SkinTextures activeSkin;
    private static SkinTextures vanillaOfPlayer;
    private static LoadedEntityModels previewModels;
    public static String lastError;

    private LocalSkinManager() {
    }

    /* ------------------------------------------------------------ lifecycle */

    public static void init() {
        try {
            Files.createDirectories(skinsDir());
        } catch (IOException e) {
            LOGGER.warn("Could not create skins folder", e);
        }
        loadData();
    }

    public static Path rootDir() {
        return FabricLoader.getInstance().getConfigDir().resolve(MOD_ID);
    }

    public static Path skinsDir() {
        return rootDir().resolve("skins");
    }

    private static Path dataFile() {
        return rootDir().resolve("profiles.json");
    }

    private static void loadData() {
        Path f = dataFile();
        if (!Files.isRegularFile(f)) return;
        try (Reader r = Files.newBufferedReader(f)) {
            Data d = GSON.fromJson(r, Data.class);
            if (d != null) {
                if (d.worlds == null) d.worlds = new LinkedHashMap<>();
                data = d;
            }
        } catch (Exception e) {
            LOGGER.warn("Could not read profiles.json, starting fresh", e);
        }
    }

    private static void save() {
        try {
            Files.createDirectories(rootDir());
            Path tmp = rootDir().resolve("profiles.json.tmp");
            Files.writeString(tmp, GSON.toJson(data));
            Files.move(tmp, dataFile(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOGGER.warn("Could not save profiles.json", e);
        }
    }

    /* --------------------------------------------------------------- worlds */

    public static void onJoin(MinecraftClient client) {
        try {
            if (client.getServer() != null) {
                // Singleplayer (or a LAN host): use the world's folder name, it never changes on rename.
                Path root = client.getServer().getSavePath(WorldSavePath.ROOT).toAbsolutePath().normalize();
                String folder = String.valueOf(root.getFileName());
                worldKey = "sp:" + folder;
                worldLabel = folder;
            } else {
                ServerInfo info = client.getCurrentServerEntry();
                String addr = (info != null && info.address != null) ? info.address.toLowerCase(Locale.ROOT) : "unknown";
                worldKey = "mp:" + addr;
                worldLabel = addr;
            }
        } catch (Exception e) {
            LOGGER.warn("Could not work out which world this is", e);
            worldKey = "unknown";
            worldLabel = "this world";
        }
        invalidate();
    }

    public static void onDisconnect() {
        worldKey = null;
        worldLabel = "";
        vanillaOfPlayer = null;
        invalidate();
    }

    public static boolean inWorld() {
        return worldKey != null;
    }

    public static String worldLabel() {
        return worldLabel;
    }

    /* -------------------------------------------------------------- entries */

    /** The entry stored for this scope (this world, or the all-worlds default). May be null. */
    public static Entry getEntry(boolean forWorld) {
        if (forWorld) {
            return worldKey == null ? null : data.worlds.get(worldKey);
        }
        return data.defaultSkin;
    }

    public static Entry getDefaultEntry() {
        return data.defaultSkin;
    }

    public static void setEntry(boolean forWorld, Entry e) {
        if (forWorld) {
            if (worldKey == null) return;
            if (e == null) data.worlds.remove(worldKey);
            else data.worlds.put(worldKey, e);
        } else {
            data.defaultSkin = (e == null || e.file == null || e.file.isEmpty()) ? null : e;
        }
        save();
        invalidate();
    }

    private static Entry effectiveEntry() {
        Entry w = worldKey != null ? data.worlds.get(worldKey) : null;
        Entry e = w != null ? w : data.defaultSkin;
        return (e == null || e.file == null || e.file.isEmpty()) ? null : e;
    }

    public static void invalidate() {
        activeValid = false;
    }

    /** Forget cached textures and re-read the PNG files from disk. */
    public static void reload() {
        LOADED.clear();
        invalidate();
    }

    /* ---------------------------------------------------------------- skins */

    /** The skin to put on the local player right now, or null for the vanilla skin. Cheap, called every frame. */
    public static SkinTextures getActiveSkin() {
        if (!activeValid) {
            activeSkin = resolve(effectiveEntry());
            activeValid = true;
        }
        return activeSkin;
    }

    /** What the menu previews show: the active custom skin, or the vanilla skin. */
    public static SkinTextures getPreviewSkin() {
        SkinTextures s = getActiveSkin();
        return s != null ? s : vanillaSkin();
    }

    public static void rememberVanilla(SkinTextures s) {
        vanillaOfPlayer = s;
    }

    public static SkinTextures vanillaSkin() {
        if (inWorld() && vanillaOfPlayer != null) return vanillaOfPlayer;
        return DefaultSkinHelper.getSteve();
    }

    public static LoadedEntityModels previewModels() {
        if (previewModels == null) previewModels = LoadedEntityModels.copy();
        return previewModels;
    }

    /** Auto-detected arm model for a file, or null if it hasn't been loaded. */
    public static Boolean detectedSlim(String file) {
        Loaded l = LOADED.get(file);
        return l == null ? null : l.slim();
    }

    /** Turns an entry into SkinTextures (loading + registering the texture if needed). Null if none/invalid. */
    public static SkinTextures resolve(Entry e) {
        if (e == null || e.file == null || e.file.isEmpty()) return null;
        try {
            Path dir = skinsDir().toAbsolutePath().normalize();
            Path path = dir.resolve(e.file).normalize();
            if (!path.startsWith(dir) || !Files.isRegularFile(path)) {
                lastError = "File not found: " + e.file;
                return null;
            }
            long mod = Files.getLastModifiedTime(path).toMillis();
            long size = Files.size(path);
            Loaded l = LOADED.get(e.file);
            if (l == null || l.modified() != mod || l.size() != size) {
                l = load(e.file, path, mod, size);
                LOADED.put(e.file, l);
            }
            boolean slim = switch (ModelMode.parse(e.model)) {
                case SLIM -> true;
                case CLASSIC -> false;
                case AUTO -> l.slim();
            };
            PlayerSkinType type = slim ? PlayerSkinType.SLIM : PlayerSkinType.WIDE;
            AssetInfo.TextureAssetInfo body = new AssetInfo.TextureAssetInfo(l.id(), l.id());
            lastError = null;
            return new SkinTextures(body, null, null, type, true);
        } catch (Exception ex) {
            lastError = ex.getMessage() != null ? ex.getMessage() : ex.toString();
            LOGGER.warn("Could not load skin {}", e.file, ex);
            return null;
        }
    }

    private static Loaded load(String fileName, Path path, long mod, long size) throws IOException {
        NativeImage raw;
        try (InputStream in = Files.newInputStream(path)) {
            raw = NativeImage.read(in);
        }
        int w = raw.getWidth();
        int h = raw.getHeight();
        if (w != 64 || (h != 64 && h != 32)) {
            raw.close();
            throw new IOException("Skin must be 64x64 (or old 64x32), this one is " + w + "x" + h);
        }
        boolean slim = h == 64 && looksSlim(raw);
        NativeImage img = fixSkin(raw);

        Identifier id = Identifier.of(MOD_ID, "skin/" + slug(fileName));
        NativeImageBackedTexture tex = new NativeImageBackedTexture(() -> MOD_ID + "/" + fileName, img);
        tex.upload();
        // Registering under the same id replaces (and frees) the previous texture of that file.
        MinecraftClient.getInstance().getTextureManager().registerTexture(id, tex);
        return new Loaded(mod, size, id, slim);
    }

    private static String slug(String name) {
        StringBuilder sb = new StringBuilder();
        for (char c : name.toLowerCase(Locale.ROOT).toCharArray()) {
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-';
            sb.append(ok ? c : '_');
        }
        return sb + "_" + Integer.toHexString(name.hashCode());
    }

    /** Slim skins leave the 4th column of the arm transparent (back face of the right arm: x=55, y=20..31). */
    private static boolean looksSlim(NativeImage img) {
        for (int y = 20; y < 32; y++) {
            if ((img.getColorArgb(55, y) >>> 24) != 0) return false;
        }
        return true;
    }

    /** Same clean-up vanilla does to downloaded skins: upgrade 64x32 skins, remove stray alpha in the base layer. */
    private static NativeImage fixSkin(NativeImage src) {
        boolean legacy = src.getHeight() == 32;
        NativeImage img = src;
        if (legacy) {
            img = new NativeImage(NativeImage.Format.RGBA, 64, 64, false);
            for (int y = 0; y < 64; y++) {
                for (int x = 0; x < 64; x++) {
                    img.setColorArgb(x, y, y < 32 ? src.getColorArgb(x, y) : 0);
                }
            }
            src.close();
            img.copyRect(4, 16, 16, 32, 4, 4, true, false);
            img.copyRect(8, 16, 16, 32, 4, 4, true, false);
            img.copyRect(0, 20, 24, 32, 4, 12, true, false);
            img.copyRect(4, 20, 16, 32, 4, 12, true, false);
            img.copyRect(8, 20, 8, 32, 4, 12, true, false);
            img.copyRect(12, 20, 16, 32, 4, 12, true, false);
            img.copyRect(44, 16, -8, 32, 4, 4, true, false);
            img.copyRect(48, 16, -8, 32, 4, 4, true, false);
            img.copyRect(40, 20, 0, 32, 4, 12, true, false);
            img.copyRect(44, 20, -8, 32, 4, 12, true, false);
            img.copyRect(48, 20, -16, 32, 4, 12, true, false);
            img.copyRect(52, 20, -8, 32, 4, 12, true, false);
        }
        setNoAlpha(img, 0, 0, 32, 16);
        if (legacy) clearOpaqueHat(img, 32, 0, 64, 32);
        setNoAlpha(img, 0, 16, 64, 32);
        setNoAlpha(img, 16, 48, 48, 64);
        return img;
    }

    private static void setNoAlpha(NativeImage img, int x0, int y0, int x1, int y1) {
        for (int x = x0; x < x1; x++) {
            for (int y = y0; y < y1; y++) {
                img.setColorArgb(x, y, img.getColorArgb(x, y) | 0xFF000000);
            }
        }
    }

    /** Old 64x32 skins have a fully opaque hat area; vanilla makes it transparent. */
    private static void clearOpaqueHat(NativeImage img, int x0, int y0, int x1, int y1) {
        for (int x = x0; x < x1; x++) {
            for (int y = y0; y < y1; y++) {
                if ((img.getColorArgb(x, y) >>> 24) < 128) return;
            }
        }
        for (int x = x0; x < x1; x++) {
            for (int y = y0; y < y1; y++) {
                img.setColorArgb(x, y, img.getColorArgb(x, y) & 0x00FFFFFF);
            }
        }
    }

    /* ---------------------------------------------------------------- files */

    public static List<String> listSkinFiles() {
        try (Stream<Path> s = Files.list(skinsDir())) {
            return s.filter(Files::isRegularFile)
                    .map(p -> p.getFileName().toString())
                    .filter(n -> n.toLowerCase(Locale.ROOT).endsWith(".png"))
                    .sorted(String.CASE_INSENSITIVE_ORDER)
                    .collect(Collectors.toList());
        } catch (IOException e) {
            return new ArrayList<>();
        }
    }

    /** Copies a PNG into the skins folder (after checking it is a valid skin) and returns its file name. */
    public static String importSkin(Path src) throws IOException {
        String name = src.getFileName().toString();
        if (!name.toLowerCase(Locale.ROOT).endsWith(".png")) {
            throw new IOException("Not a .png file: " + name);
        }
        try (InputStream in = Files.newInputStream(src); NativeImage img = NativeImage.read(in)) {
            int w = img.getWidth();
            int h = img.getHeight();
            if (w != 64 || (h != 64 && h != 32)) {
                throw new IOException(name + " is " + w + "x" + h + " (needs 64x64 or 64x32)");
            }
        }
        Files.createDirectories(skinsDir());
        Path dir = skinsDir().toAbsolutePath().normalize();
        if (src.toAbsolutePath().normalize().getParent() != null
                && src.toAbsolutePath().normalize().getParent().equals(dir)) {
            return name; // already in the skins folder
        }
        String base = name.substring(0, name.length() - 4);
        Path target = dir.resolve(name);
        int n = 2;
        while (Files.exists(target)) {
            target = dir.resolve(base + " (" + n++ + ").png");
        }
        Files.copy(src, target);
        return target.getFileName().toString();
    }

    public static void openSkinsFolder() {
        try {
            Files.createDirectories(skinsDir());
            String dir = skinsDir().toAbsolutePath().toString();
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            ProcessBuilder pb;
            if (os.contains("win")) pb = new ProcessBuilder("explorer.exe", dir);
            else if (os.contains("mac")) pb = new ProcessBuilder("open", dir);
            else pb = new ProcessBuilder("xdg-open", dir);
            pb.start();
        } catch (Exception e) {
            LOGGER.warn("Could not open the skins folder", e);
        }
    }
}
