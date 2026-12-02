package com.localskin.screen;

import com.localskin.LocalSkinManager;
import com.localskin.LocalSkinManager.Entry;
import com.localskin.LocalSkinManager.ModelMode;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.PlayerSkinWidget;
import net.minecraft.entity.player.SkinTextures;
import net.minecraft.text.Text;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class SkinScreen extends Screen {
    private final Screen parent;
    private boolean editWorld;

    /** null = "use the all-worlds default" (world scope only), "" = vanilla skin, otherwise a file in the skins folder. */
    private List<String> choices = new ArrayList<>();
    private int choiceIndex;
    private ModelMode mode = ModelMode.AUTO;
    private SkinTextures previewSkin = LocalSkinManager.vanillaSkin();
    private String status = "";

    private ButtonWidget nameButton;
    private ButtonWidget modelButton;

    public SkinScreen(Screen parent) {
        this(parent, LocalSkinManager.inWorld());
    }

    private SkinScreen(Screen parent, boolean editWorld) {
        super(Text.literal("Skin Changer"));
        this.parent = parent;
        this.editWorld = editWorld && LocalSkinManager.inWorld();
    }

    @Override
    protected void init() {
        rebuildChoices();
        refreshPreview();

        int colW = 200;
        int previewW = 100;
        int gap = 10;
        int startX = (this.width - (previewW + gap + colW)) / 2;
        int top = Math.max(38, this.height / 2 - 86);
        int cx = startX + previewW + gap;

        PlayerSkinWidget preview = new PlayerSkinWidget(previewW, 140, LocalSkinManager.previewModels(), () -> this.previewSkin);
        preview.setPosition(startX, top);
        this.addDrawableChild(preview);

        int y = top;
        if (LocalSkinManager.inWorld()) {
            String scope = this.editWorld ? "Applies to: This world" : "Applies to: All worlds (default)";
            this.addDrawableChild(ButtonWidget.builder(Text.literal(scope),
                    b -> this.client.setScreen(new SkinScreen(this.parent, !this.editWorld)))
                    .dimensions(cx, y, colW, 20).build());
        }
        y += 24;

        this.addDrawableChild(ButtonWidget.builder(Text.literal("<"), b -> step(-1))
                .dimensions(cx, y, 20, 20).build());
        this.nameButton = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> step(1))
                .dimensions(cx + 22, y, colW - 44, 20).build());
        this.addDrawableChild(ButtonWidget.builder(Text.literal(">"), b -> step(1))
                .dimensions(cx + colW - 20, y, 20, 20).build());
        y += 24;

        this.modelButton = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
            this.mode = this.mode.next();
            applyChoice();
        }).dimensions(cx, y, colW, 20).build());
        y += 24;

        this.addDrawableChild(ButtonWidget.builder(Text.literal("Open skins folder"), b -> LocalSkinManager.openSkinsFolder())
                .dimensions(cx, y, colW / 2 - 2, 20).build());
        this.addDrawableChild(ButtonWidget.builder(Text.literal("Reload"), b -> {
            LocalSkinManager.reload();
            rebuildChoices();
            refreshPreview();
            refreshLabels();
            this.status = "Reloaded skins from disk.";
        }).dimensions(cx + colW / 2 + 2, y, colW / 2 - 2, 20).build());
        y += 28;

        this.addDrawableChild(ButtonWidget.builder(Text.literal("Done"), b -> this.close())
                .dimensions(cx, y, colW, 20).build());

        refreshLabels();
    }

    /* ------------------------------------------------------------ choices */

    private void rebuildChoices() {
        List<String> files = LocalSkinManager.listSkinFiles();
        this.choices = new ArrayList<>();
        if (this.editWorld) this.choices.add(null); // inherit the default
        this.choices.add("");                        // vanilla
        this.choices.addAll(files);

        Entry cur = LocalSkinManager.getEntry(this.editWorld);
        if (cur == null) {
            this.choiceIndex = 0;
        } else if (cur.file == null || cur.file.isEmpty()) {
            this.choiceIndex = this.choices.indexOf("");
        } else {
            int idx = this.choices.indexOf(cur.file);
            this.choiceIndex = idx >= 0 ? idx : this.choices.indexOf("");
        }
        if (this.choiceIndex < 0) this.choiceIndex = 0;
        this.mode = ModelMode.parse(cur != null ? cur.model : "auto");
    }

    private void step(int delta) {
        int n = this.choices.size();
        this.choiceIndex = ((this.choiceIndex + delta) % n + n) % n;
        applyChoice();
    }

    /** Saves the current selection for the current scope immediately, so nothing is lost if you just press Esc. */
    private void applyChoice() {
        String file = this.choices.get(this.choiceIndex);
        if (file == null) {
            LocalSkinManager.setEntry(this.editWorld, null);
        } else {
            LocalSkinManager.setEntry(this.editWorld, new Entry(file, this.mode));
        }
        this.status = "";
        refreshPreview();
        if (file != null && !file.isEmpty() && LocalSkinManager.lastError != null) {
            this.status = "Could not load: " + LocalSkinManager.lastError;
        }
        refreshLabels();
    }

    private void refreshPreview() {
        Entry e = LocalSkinManager.getEntry(this.editWorld);
        if (this.editWorld && e == null) e = LocalSkinManager.getDefaultEntry();
        SkinTextures s = LocalSkinManager.resolve(e);
        this.previewSkin = s != null ? s : LocalSkinManager.vanillaSkin();
    }

    private void refreshLabels() {
        if (this.nameButton == null || this.modelButton == null) return;
        String file = this.choices.get(this.choiceIndex);
        this.nameButton.setMessage(Text.literal(choiceLabel(file)));

        boolean hasFile = file != null && !file.isEmpty();
        this.modelButton.active = hasFile;
        String modelText = "Model: " + this.mode.label;
        if (hasFile && this.mode == ModelMode.AUTO) {
            Boolean slim = LocalSkinManager.detectedSlim(file);
            if (slim != null) modelText += slim ? " (Slim)" : " (Classic)";
        }
        this.modelButton.setMessage(Text.literal(modelText));
    }

    private static String choiceLabel(String file) {
        if (file == null) return "Use default skin";
        if (file.isEmpty()) return "Vanilla skin";
        String n = file.toLowerCase().endsWith(".png") ? file.substring(0, file.length() - 4) : file;
        return n.length() > 24 ? n.substring(0, 23) + "…" : n;
    }

    /* ------------------------------------------------------------- events */

    /**
     * Drag a .png onto the game window while this screen is open.
     * (No @Override on purpose: if a future mapping renames this hook the mod still compiles; drag-and-drop
     * just stops working and the folder button still does.)
     */
    public void onFilesDropped(List<Path> paths) {
        String last = null;
        String error = null;
        for (Path p : paths) {
            try {
                last = LocalSkinManager.importSkin(p);
            } catch (IOException e) {
                error = e.getMessage();
            }
        }
        if (last != null) {
            rebuildChoices();
            int idx = this.choices.indexOf(last);
            if (idx >= 0) {
                this.choiceIndex = idx;
                this.mode = ModelMode.AUTO;
                applyChoice();
                if (this.status.isEmpty()) this.status = "Imported " + last;
            }
        } else if (error != null) {
            this.status = error;
        }
    }

    @Override
    public void close() {
        this.client.setScreen(this.parent);
    }

    /* ------------------------------------------------------------- render */

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        // Note: do NOT call renderBackground() here; in 1.21.6+ the game already draws it before render().
        super.render(context, mouseX, mouseY, delta);

        centered(context, this.title.getString(), 12, 0xFFFFFFFF);
        String scope = this.editWorld
                ? "Editing: this world (" + LocalSkinManager.worldLabel() + ")"
                : "Editing: all worlds (default skin, also used on this menu)";
        centered(context, scope, 24, 0xFFA0A0A0);

        if (!this.status.isEmpty()) {
            centered(context, this.status, this.height - 42, 0xFFFFDD55);
        }
        centered(context, "Drop a skin .png onto this window, or use \"Open skins folder\" and press Reload.", this.height - 28, 0xFF888888);
        centered(context, "Skins must be 64x64 (or old 64x32). Everything stays on this PC.", this.height - 16, 0xFF888888);
    }

    private void centered(DrawContext context, String s, int y, int color) {
        Text t = Text.literal(s);
        int x = (this.width - this.textRenderer.getWidth(t)) / 2;
        context.drawTextWithShadow(this.textRenderer, t, x, y, color);
    }
}
