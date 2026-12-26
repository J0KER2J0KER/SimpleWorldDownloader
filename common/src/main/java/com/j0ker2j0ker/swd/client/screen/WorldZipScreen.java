package com.j0ker2j0ker.swd.client.screen;

import com.j0ker2j0ker.swd.client.Swd;
import com.j0ker2j0ker.swd.client.download.WorldZipper;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class WorldZipScreen extends Screen {

    private static final int WHITE = 0xFFFFFFFF;
    private static final int GRAY = 0xFFAAAAAA;
    private static final int GREEN = 0xFF55FF55;
    private static final int RED = 0xFFFF5555;
    private static final int YELLOW = 0xFFFFFF55;

    private final WorldZipper.PackJob job;
    @Nullable
    private final Screen parent;
    private Button shareButton;
    @Nullable
    private Checkbox dontAskAgainCheckbox;
    private boolean dontAskAgain;

    public WorldZipScreen(WorldZipper.PackJob job, @Nullable Screen parent) {
        super(Component.translatable("swd.zip.title"));
        this.job = job;
        this.parent = parent;
        this.job.clearShareFeedback();
    }

    public WorldZipper.PackJob getJob() {
        return job;
    }

    @Nullable
    public Screen getParentScreen() {
        return parent;
    }

    @Override
    protected void init() {
        int centerX = this.width / 2;
        int buttonY = this.height / 2 + 55;

        this.shareButton = Button.builder(
                        Component.translatable("swd.zip.button.share"),
                        button -> {
                            WorldZipper.requestShare(this.job);
                            this.updateShareButton();
                        })
                .pos(centerX - 155, buttonY)
                .width(150)
                .build();
        this.addRenderableWidget(this.shareButton);
        this.addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> this.onClose())
                .pos(centerX + 5, buttonY)
                .width(150)
                .build());

        if (Swd.CONFIG != null && Swd.CONFIG.zipAfterDownload) {
            this.dontAskAgainCheckbox = Checkbox.builder(
                            Component.translatable("swd.zip.checkbox.dont_ask_again"), this.font)
                    .pos(centerX, buttonY + 28)
                    .maxWidth(Math.min(380, Math.max(80, this.width - 40)))
                    .selected(this.dontAskAgain)
                    .onValueChange((checkbox, selected) -> this.dontAskAgain = selected)
                    .build();
            this.dontAskAgainCheckbox.setX(
                    centerX - this.dontAskAgainCheckbox.getWidth() / 2);
            this.addRenderableWidget(this.dontAskAgainCheckbox);
        } else {
            this.dontAskAgainCheckbox = null;
        }
        this.updateShareButton();
    }

    @Override
    public void tick() {
        super.tick();
        this.updateShareButton();
    }

    private void updateShareButton() {
        if (this.shareButton == null) return;
        WorldZipper.PackJob.State state = this.job.getState();
        this.shareButton.active = (state == WorldZipper.PackJob.State.PACKING
                || state == WorldZipper.PackJob.State.READY)
                && !this.job.isShareBusy();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        super.extractRenderState(graphics);

        graphics.nextStratum();
        graphics.centeredText(this.font, this.title, this.width / 2, 35, WHITE);

        List<StatusLine> lines = this.statusLines();
        int maxWidth = Math.min(380, Math.max(80, this.width - 40));
        List<FormattedCharSequence> wrapped = new ArrayList<>();
        List<Integer> colors = new ArrayList<>();
        int totalHeight = 0;
        for (StatusLine line : lines) {
            for (FormattedCharSequence sequence : this.font.split(line.text(), maxWidth)) {
                wrapped.add(sequence);
                colors.add(line.color());
                totalHeight += this.font.lineHeight + 3;
            }
        }

        int areaTop = 60;
        int areaBottom = this.height / 2 + 45;
        int y = Math.max(areaTop, (areaTop + areaBottom - totalHeight) / 2);
        for (int i = 0; i < wrapped.size(); i++) {
            graphics.centeredText(this.font, wrapped.get(i), this.width / 2, y, colors.get(i));
            y += this.font.lineHeight + 3;
        }
    }

    private List<StatusLine> statusLines() {
        List<StatusLine> lines = new ArrayList<>();
        Path zipPath = this.job.getZipPath();

        switch (this.job.getState()) {
            case PACKING -> lines.add(new StatusLine(
                    Component.translatable("swd.zip.status.packing"), WHITE));
            case READY -> lines.add(new StatusLine(
                    Component.translatable("swd.zip.status.ready"), GREEN));
            case ERROR -> {
                String reason = this.job.getErrorMessage();
                if (reason == null || reason.isBlank()) reason = "Unknown error";
                lines.add(new StatusLine(
                        Component.translatable("swd.zip.status.error", reason), RED));
            }
            case CANCELLED -> {
            }
        }

        if (this.job.getState() == WorldZipper.PackJob.State.PACKING
                || this.job.getState() == WorldZipper.PackJob.State.READY) {
            lines.add(new StatusLine(Component.literal(zipPath.toString()), GRAY));
        }

        if (this.job.isCopyPending() || this.job.isCopyInProgress()) {
            lines.add(new StatusLine(
                    Component.translatable("swd.zip.share.copying"), YELLOW));
        }

        String shareError = this.job.getShareErrorReason();
        if (shareError != null) {
            lines.add(new StatusLine(
                    Component.translatable("swd.zip.share.error", shareError, zipPath.toString()), RED));
        } else if (this.job.getCopiedTo() != null) {
            lines.add(new StatusLine(
                    Component.translatable("swd.zip.share.success",
                            this.job.getCopiedTo().toString()), GREEN));
        }

        return lines;
    }

    @Override
    public void onClose() {
        if (this.dontAskAgain && Swd.CONFIG != null) {
            Swd.CONFIG.zipAfterDownload = false;
            Swd.CONFIG.save();
        }
        this.minecraft.setScreenAndShow(this.parent);
    }

    public void forceClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreenAndShow(this.parent);
        }
    }

    private record StatusLine(Component text, int color) {
    }
}
