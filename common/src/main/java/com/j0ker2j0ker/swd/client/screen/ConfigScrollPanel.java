package com.j0ker2j0ker.swd.client.screen;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractScrollArea;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import java.util.ArrayList;
import java.util.List;

final class ConfigScrollPanel extends AbstractScrollArea {

    private final List<AbstractWidget> widgets = new ArrayList<>();
    private final SwdConfigScreen screen;

    ConfigScrollPanel(SwdConfigScreen screen, int x, int y, int width, int height) {
        super(x, y, width, height,
                Component.translatable("swd.screen.config.title"),
                AbstractScrollArea.defaultSettings(12));

        this.screen = screen;
    }

    void addWidget(AbstractWidget widget) {
        this.widgets.add(widget);
        this.updateChildPositions();
    }

    @Override
    public void setScrollAmount(double scrollAmount) {
        super.setScrollAmount(scrollAmount);
        this.updateChildPositions();
    }

    private void updateChildPositions() {
        int offset = (int) this.scrollAmount();
        screen.updateEntryPositions(this.getY(), offset);
    }

    @Override
    protected int contentHeight() {
        return 340;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput narrationElementOutput) {
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
        int mouseX = graphics.mouseX();
        int mouseY = graphics.mouseY();
        graphics.enableScissor(
                this.getX(),
                this.getY(),
                this.getRight(),
                this.getBottom());

        graphics.nextStratum();

        this.updateChildPositions();

        screen.renderEntryLabels(graphics, this.getY(), mouseX, mouseY);

        for (AbstractWidget widget : this.widgets) {
            widget.extractRenderState(graphics);
        }

        graphics.disableScissor();
        this.extractScrollbar(graphics);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!this.visible || !this.active) {
            return false;
        }

        if (this.updateScrolling(event)) {
            return true;
        }

        if (!this.isMouseOver(event.x(), event.y())) {
            return false;
        }

        for (int i = this.widgets.size() - 1; i >= 0; i--) {
            AbstractWidget widget = this.widgets.get(i);
            if (widget.mouseClicked(event, doubleClick)) {
                this.setFocusedWidget(widget);
                return true;
            }
        }

        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        boolean handled = false;

        for (AbstractWidget widget : this.widgets) {
            handled |= widget.mouseReleased(event);
        }

        this.onRelease(event);
        return handled;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        for (AbstractWidget widget : this.widgets) {
            if (widget.isFocused() && widget.mouseDragged(event, dx, dy)) {
                return true;
            }
        }

        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public void mouseMoved(double x, double y) {
        for (AbstractWidget widget : this.widgets) {
            widget.mouseMoved(x, y);
        }
    }

    @Override
    public boolean mouseScrolled(
            double mouseX, double mouseY, double scrollX, double scrollY) {
        if (!this.isMouseOver(mouseX, mouseY)) {
            return false;
        }

        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        for (AbstractWidget widget : this.widgets) {
            if (widget.isFocused() && widget.keyPressed(event)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        for (AbstractWidget widget : this.widgets) {
            if (widget.isFocused() && widget.keyReleased(event)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        for (AbstractWidget widget : this.widgets) {
            if (widget.isFocused() && widget.charTyped(event)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean isMouseOver(double mouseX, double mouseY) {
        return mouseX >= this.getX()
                && mouseX < this.getRight()
                && mouseY >= this.getY()
                && mouseY < this.getBottom();
    }

    private void setFocusedWidget(@Nullable GuiEventListener focused) {
        for (AbstractWidget widget : this.widgets) {
            widget.setFocused(widget == focused);
        }
    }

}
