package kr.br;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.entity.BipedEntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.feature.ArmorFeatureRenderer;
import net.minecraft.client.render.entity.model.ArmorEntityModel;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public class BrClient implements ClientModInitializer {
    static class BotRenderer extends BipedEntityRenderer<BotEntity, PlayerEntityModel<BotEntity>> {
        BotRenderer(EntityRendererFactory.Context c) {
            super(c, new PlayerEntityModel<>(c.getPart(EntityModelLayers.PLAYER), false), 0.5f);
            addFeature(new ArmorFeatureRenderer<>(this,
                new ArmorEntityModel<>(c.getPart(EntityModelLayers.PLAYER_INNER_ARMOR)),
                new ArmorEntityModel<>(c.getPart(EntityModelLayers.PLAYER_OUTER_ARMOR)), c.getModelManager()));
        }
        @Override
        public Identifier getTexture(BotEntity e) { return BrMod.id("textures/entity/bot" + Math.floorMod(e.getUuid().hashCode(), 32) + ".png"); }
    }

    static class Menu extends Screen {
        private static int count = 20, level = 1, size = 1;
        private static final String[] SIZES = {"300블록", "500블록", "700블록"};
        private static final String[] LEVELS = {"쉬움", "보통", "어려움"};
        Menu() { super(Text.literal("봇 배틀로얄")); }

        private void button(String label, int x, int y, int w, Runnable r) {
            addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> r.run()).dimensions(x, y, w, 20).build());
        }

        @Override
        protected void init() {
            int x = width / 2, y = height / 2;
            int[] steps = {-50, -10, -1, 1, 10, 50};
            for (int i = 0; i < 6; i++) {
                int s = steps[i];
                button((s > 0 ? "+" : "") + s, x - 102 + i * 34, y - 30, 33, () -> count = Math.max(2, Math.min(200, count + s)));
            }
            button("난이도 변경", x - 100, y, 98, () -> level = (level + 1) % 3);
            button("맵 크기 변경", x + 2, y, 98, () -> size = (size + 1) % 3);
            button("게임 시작", x - 100, y + 26, 98, () -> command("br start " + count + " " + level + " " + size));
            button("게임 중단", x + 2, y + 26, 98, () -> command("br stop"));
        }

        private void command(String c) {
            if (client != null && client.player != null) client.player.networkHandler.sendChatCommand(c);
            close();
        }

        @Override
        public void renderBackground(DrawContext d, int mx, int my, float delta) {
            super.renderBackground(d, mx, my, delta);
            int x = width / 2, y = height / 2;
            d.fill(x - 112, y - 82, x + 112, y + 58, 0xE0181C28);
            d.fill(x - 112, y - 82, x + 112, y - 78, 0xFFE04848);
        }

        @Override
        public void render(DrawContext d, int mx, int my, float delta) {
            super.render(d, mx, my, delta);
            int x = width / 2, y = height / 2;
            d.drawCenteredTextWithShadow(textRenderer, title, x, y - 70, 0xFFD860);
            d.drawCenteredTextWithShadow(textRenderer, "인원 " + count + "명 · " + LEVELS[level] + " · " + SIZES[size], x, y - 48, 0xFFFFFF);
        }

        @Override
        public boolean shouldPause() { return false; }
    }

    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(ModContent.BOT, BotRenderer::new);
        KeyBinding menu = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.botroyale.menu", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, "key.categories.botroyale"));
        KeyBinding skill = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.botroyale.skill", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_R, "key.categories.botroyale"));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (menu.wasPressed()) if (mc.player != null) mc.setScreen(new Menu());
            while (skill.wasPressed()) if (mc.player != null) mc.player.networkHandler.sendChatCommand("br skill");
        });
    }
}
