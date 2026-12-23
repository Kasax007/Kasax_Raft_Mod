package net.kasax.raft.content.decor.client.aquarium;

import net.kasax.raft.Raft;
import net.kasax.raft.content.decor.aquarium.AquariumItems;
import net.kasax.raft.content.decor.aquarium.AquariumMenu;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

/**
 * The window of an aquarium: a picture of the tank with the slots for animals in the water and those for decorations in
 * the sand. It grows with the tank up to nine blocks; for more there are pages (arrows or mouse wheel).
 */
public class AquariumScreen extends AbstractContainerScreen<AquariumMenu> {
    private static final Identifier TEXTURE = Raft.id("textures/gui/container/aquarium.png");
    private static final Identifier TANK = Raft.id("textures/gui/container/aquarium_tank.png");
    /** Height of the window below the slots of the tank, and where it is in the texture. */
    private static final int BOTTOM = 96;
    private static final int BOTTOM_V = 18;
    /** Where the picture for one, two and three rows begins in its texture. */
    private static final int[] TANK_V = {0, 47, 130};
    private static final int TANK_WIDTH = 166;

    private static final int ARROW_WIDTH = 10;
    private static final int ARROW_HEIGHT = 9;
    private static final int ARROW_Y = 5;
    private static final int LEFT_ARROW_X = 127;
    private static final int RIGHT_ARROW_X = 159;

    public AquariumScreen(AquariumMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 176, menu.height());
        this.inventoryLabelY = this.imageHeight - 94;
    }

    // ------------------------------------------------------------------------------------------------- drawing
    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractBackground(graphics, mouseX, mouseY, delta);
        int middle = imageHeight - BOTTOM - AquariumMenu.TANK_TOP;
        blit(graphics, 0, 0, 0, 0, imageWidth, AquariumMenu.TANK_TOP);
        graphics.blit(RenderPipelines.GUI_TEXTURED, TEXTURE, leftPos, topPos + AquariumMenu.TANK_TOP, 0, AquariumMenu.TANK_TOP,
                imageWidth, middle, imageWidth, 1, 256, 256);
        blit(graphics, 0, imageHeight - BOTTOM, 0, BOTTOM_V, imageWidth, BOTTOM);
        graphics.blit(RenderPipelines.GUI_TEXTURED, TANK, leftPos + 5, topPos + AquariumMenu.TANK_TOP, 0, TANK_V[menu.rows() - 1],
                TANK_WIDTH, 36 * menu.rows() + 11, 256, 256);
        for (Slot slot : menu.slots) {
            if (!(slot instanceof AquariumMenu.TankSlot tank)) break;
            if (slot.isActive()) blit(graphics, slot.x - 1, slot.y - 1, tank.kind == AquariumItems.Kind.FISH ? 176 : 194, 0, 18, 18);
        }
        if (menu.pages() > 1) {
            arrow(graphics, LEFT_ARROW_X, 176, menu.page() > 0, mouseX, mouseY);
            arrow(graphics, RIGHT_ARROW_X, 186, menu.page() < menu.pages() - 1, mouseX, mouseY);
        }
    }

    private void arrow(GuiGraphicsExtractor graphics, int x, int u, boolean usable, int mouseX, int mouseY) {
        int look = !usable ? 2 : overArrow(x, mouseX, mouseY) ? 1 : 0;
        blit(graphics, x, ARROW_Y, u, 18 + look * ARROW_HEIGHT, ARROW_WIDTH, ARROW_HEIGHT);
    }

    private void blit(GuiGraphicsExtractor graphics, int x, int y, int u, int v, int width, int height) {
        graphics.blit(RenderPipelines.GUI_TEXTURED, TEXTURE, leftPos + x, topPos + y, u, v, width, height, 256, 256);
    }

    @Override
    protected void extractLabels(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        super.extractLabels(graphics, mouseX, mouseY);
        if (menu.pages() > 1) {
            String page = menu.page() + 1 + "/" + menu.pages();
            int middle = (LEFT_ARROW_X + ARROW_WIDTH + RIGHT_ARROW_X) / 2;
            graphics.text(font, page, middle - font.width(page) / 2, titleLabelY, 0xFF404040, false);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        if (hoveredSlot instanceof AquariumMenu.TankSlot slot && !slot.hasItem() && menu.getCarried().isEmpty()) {
            graphics.setTooltipForNextFrame(Component.translatable(slot.kind == AquariumItems.Kind.FISH
                    ? "container.raft.aquarium.fish_hint" : "container.raft.aquarium.decoration_hint"), mouseX, mouseY);
        }
    }

    // ------------------------------------------------------------------------------------------------- pages
    private boolean overArrow(int x, double mouseX, double mouseY) {
        return isHovering(x, ARROW_Y - 1, ARROW_WIDTH, ARROW_HEIGHT + 2, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (menu.pages() > 1) {
            int turn = overArrow(LEFT_ARROW_X, event.x(), event.y()) ? -1 : overArrow(RIGHT_ARROW_X, event.x(), event.y()) ? 1 : 0;
            if (turn != 0) {
                if (turnPage(turn)) {
                    minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                }
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (super.mouseScrolled(x, y, scrollX, scrollY)) return true;
        return scrollY != 0 && isHovering(0, 0, imageWidth, imageHeight - BOTTOM, x, y) && turnPage(scrollY > 0 ? -1 : 1);
    }

    private boolean turnPage(int by) {
        int page = menu.page();
        menu.page(page + by);
        return menu.page() != page;
    }
}
