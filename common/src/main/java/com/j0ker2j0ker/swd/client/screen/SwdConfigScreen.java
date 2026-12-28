package com.j0ker2j0ker.swd.client.screen;

import com.j0ker2j0ker.swd.client.Swd;
import com.j0ker2j0ker.swd.client.download.WorldZipper;
import com.j0ker2j0ker.swd.client.util.SwdConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

public class SwdConfigScreen extends Screen {
    private final Screen parent;
    private final List<SettingEntry> settings = new ArrayList<>();

    private ConfigScrollPanel scrollPanel;

    // description texts
    private static final List<Component> NAME_DESC = List.of(
            Component.translatable("swd.tooltip.save_world_to.1"),
            Component.translatable("swd.tooltip.save_world_to.2"),
            Component.translatable("swd.tooltip.save_world_to.3")
    );

    private static final List<Component> AUTO_DESC = List.of(
            Component.translatable("swd.tooltip.auto_download.1"),
            Component.translatable("swd.tooltip.auto_download.2")
    );

    private static final List<Component> RESUME_DESC = List.of(
            Component.translatable("swd.tooltip.resume_downloads.1"),
            Component.translatable("swd.tooltip.resume_downloads.2")
    );

    private static final List<Component> STOP_ON_DEATH_DESC = List.of(
            Component.translatable("swd.tooltip.stop_saving_on_death.1"),
            Component.translatable("swd.tooltip.stop_saving_on_death.2")
    );

    private static final List<Component> NOTIFICATION_DESC = List.of(
            Component.translatable("swd.tooltip.notification_mode.1"),
            Component.translatable("swd.tooltip.notification_mode.2")
    );

    private static final List<Component> ENTITIES_DESC = List.of(
            Component.translatable("swd.tooltip.include_entities.1"),
            Component.translatable("swd.tooltip.include_entities.2")
    );

    private static final List<Component> SCOREBOARD_DESC = List.of(
            Component.translatable("swd.tooltip.include_scoreboard.1"),
            Component.translatable("swd.tooltip.include_scoreboard.2")
    );

    private static final List<Component> PLAYER_DATA_DESC = List.of(
            Component.translatable("swd.tooltip.include_player_data.1"),
            Component.translatable("swd.tooltip.include_player_data.2")
    );

    private static final List<Component> RESOURCE_PACKS_DESC = List.of(
            Component.translatable("swd.tooltip.include_resource_packs.1"),
            Component.translatable("swd.tooltip.include_resource_packs.2")
    );

    private static final List<Component> LOCK_UNTRADED_DESC = List.of(
            Component.translatable("swd.tooltip.lock_untraded_villagers.1"),
            Component.translatable("swd.tooltip.lock_untraded_villagers.2")
    );

    private static final List<Component> SAVE_DISTANCE_DESC = List.of(
            Component.translatable("swd.tooltip.save_distance.1"),
            Component.translatable("swd.tooltip.save_distance.2")
    );

    private static final List<Component> CHUNK_MAP_DESC = List.of(
            Component.translatable("swd.tooltip.chunk_map.1"),
            Component.translatable("swd.tooltip.chunk_map.2")
    );

    private static final List<Component> ZIP_AFTER_DOWNLOAD_DESC = List.of(
            Component.translatable("swd.tooltip.zip_after_download.1"),
            Component.translatable("swd.tooltip.zip_after_download.2")
    );

    public SwdConfigScreen(Screen parent) {
        super(Component.translatable("swd.screen.config.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.settings.clear();

        int centerX = this.width / 2;
        int contentTop = 55;
        int contentBottom = this.height - 65;
        int panelWidth = 390;
        int panelX = centerX - panelWidth / 2;
        int panelHeight = Math.max(1, contentBottom - contentTop);

        this.scrollPanel = new ConfigScrollPanel(this, panelX, contentTop, panelWidth, panelHeight);

        int labelX = panelX + 8;
        int controlX = panelX + 190;

        this.settings.add(new StringSettingEntry(
                Component.translatable("swd.screen.config.label.save_world_to"),
                NAME_DESC, labelX, 15, controlX, 10, 110, 20,
                () -> Swd.CONFIG.saveWorldTo != null ? Swd.CONFIG.saveWorldTo : "",
                value -> Swd.CONFIG.saveWorldTo = value
        ));

        this.settings.add(new BooleanSettingEntry(
                Component.translatable("swd.screen.config.label.auto_download"),
                AUTO_DESC, labelX, 45, controlX, 40,
                () -> Swd.CONFIG.autoDownload,
                value -> Swd.CONFIG.autoDownload = value
        ));

        this.settings.add(new BooleanSettingEntry(
                Component.translatable("swd.screen.config.label.resume_downloads"),
                RESUME_DESC, labelX, 70, controlX, 65,
                () -> Swd.CONFIG.resumeDownloads,
                value -> Swd.CONFIG.resumeDownloads = value
        ));

        this.settings.add(new BooleanSettingEntry(
                Component.translatable("swd.screen.config.label.stop_saving_on_death"),
                STOP_ON_DEATH_DESC, labelX, 95, controlX, 90,
                () -> Swd.CONFIG.stopSavingOnDeath,
                value -> Swd.CONFIG.stopSavingOnDeath = value
        ));

        this.settings.add(new EnumSettingEntry<>(
                Component.translatable("swd.screen.config.label.notification_mode"),
                NOTIFICATION_DESC, labelX, 120, controlX, 115, 150,
                SwdConfig.NotificationMode.class,
                mode -> Component.translatable("swd.screen.config.notification_mode." + mode.name().toLowerCase(Locale.ROOT)),
                () -> Swd.CONFIG.notificationMode,
                value -> Swd.CONFIG.notificationMode = value
        ));

        this.settings.add(new BooleanSettingEntry(
                Component.translatable("swd.screen.config.label.include_entities"),
                ENTITIES_DESC, labelX, 145, controlX, 140,
                () -> Swd.CONFIG.includeEntities,
                value -> Swd.CONFIG.includeEntities = value
        ));

        this.settings.add(new BooleanSettingEntry(
                Component.translatable("swd.screen.config.label.include_scoreboard"),
                SCOREBOARD_DESC, labelX, 170, controlX, 165,
                () -> Swd.CONFIG.includeScoreboard,
                value -> Swd.CONFIG.includeScoreboard = value
        ));

        this.settings.add(new BooleanSettingEntry(
                Component.translatable("swd.screen.config.label.include_player_data"),
                PLAYER_DATA_DESC, labelX, 195, controlX, 190,
                () -> Swd.CONFIG.includePlayerData,
                value -> Swd.CONFIG.includePlayerData = value
        ));

        this.settings.add(new BooleanSettingEntry(
                Component.translatable("swd.screen.config.label.include_resource_packs"),
                RESOURCE_PACKS_DESC, labelX, 220, controlX, 215,
                () -> Swd.CONFIG.includeResourcePacks,
                value -> Swd.CONFIG.includeResourcePacks = value
        ));

        this.settings.add(new BooleanSettingEntry(
                Component.translatable("swd.screen.config.label.lock_untraded_villagers"),
                LOCK_UNTRADED_DESC, labelX, 245, controlX, 240,
                () -> Swd.CONFIG.lockUntradedVillagers,
                value -> Swd.CONFIG.lockUntradedVillagers = value
        ));

        this.settings.add(new SaveDistanceSliderSettingEntry(
                Component.translatable("swd.screen.config.label.save_distance"), SAVE_DISTANCE_DESC,
                labelX, 270, controlX, 265, 150,
                () -> Swd.CONFIG.saveDistance,
                value -> Swd.CONFIG.saveDistance = value
        ));

        this.settings.add(new IntegerSliderSettingEntry(
                Component.translatable("swd.screen.config.label.chunk_resave_delay"), List.of(),
                labelX, 295, controlX, 290, 150,
                () -> Swd.CONFIG.chunkResaveDelaySeconds,
                value -> Swd.CONFIG.chunkResaveDelaySeconds = value
        ));

        this.settings.add(new EnumSettingEntry<>(
                Component.translatable("swd.screen.config.label.chunk_map"),
                CHUNK_MAP_DESC, labelX, 320, controlX, 315, 150,
                SwdConfig.ChunkMapMode.class,
                mode -> Component.translatable("swd.screen.config.chunk_map_mode." + mode.name().toLowerCase(Locale.ROOT)),
                () -> Swd.CONFIG.chunkMapMode,
                value -> Swd.CONFIG.chunkMapMode = value
        ));

        this.settings.add(new BooleanSettingEntry(
                Component.translatable("swd.screen.config.label.zip_after_download"),
                ZIP_AFTER_DOWNLOAD_DESC, labelX, 345, controlX, 340,
                () -> Swd.CONFIG.zipAfterDownload,
                value -> Swd.CONFIG.zipAfterDownload = value
        ));

        this.settings.add(new ButtonSettingEntry(
                labelX, 375, panelWidth - 16,
                WorldZipper::canShareLastWorld,
                () -> WorldZipper.shareLastWorld(this)
        ));

        for (SettingEntry setting : this.settings) {
            setting.addWidgets(this.scrollPanel);
        }

        this.addRenderableWidget(this.scrollPanel);

        this.addRenderableWidget(Button.builder(Component.translatable("swd.button.save"),
                        button -> {
                            for (SettingEntry setting : this.settings) {
                                setting.applyToConfig();
                            }
                            Swd.CONFIG.save();
                            this.onClose();
                        }).pos(centerX - 155, this.height - 45).width(150).build());

        this.addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> this.onClose())
                .pos(centerX + 5, this.height - 45).width(150).build());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        super.extractRenderState(graphics);

        graphics.nextStratum();
        graphics.centeredText(this.font, this.title, this.width / 2, 20, 0xFFFFFFFF);
    }

    @Override
    public void onClose() {
        this.minecraft.setScreenAndShow(parent);
    }

    void updateEntryPositions(int panelY, int scrollOffset) {
        for (SettingEntry setting : settings) {
            setting.updateWidgetPosition(panelY, scrollOffset);
        }
    }

    void renderEntryLabels(GuiGraphicsExtractor graphics, int panelY, int mouseX, int mouseY) {
        for (SettingEntry setting : settings) {
            setting.renderLabel(this.font, graphics, panelY, mouseX, mouseY);
        }
    }

    private abstract class SettingEntry {
        private final Component label;
        private final List<Component> tooltip;
        private final int labelX;
        private final int controlX;
        private final int baseLabelY;

        protected SettingEntry(
                Component label, List<Component> tooltip, int labelX, int labelY, int controlX) {
            this.label = label;
            this.tooltip = tooltip;
            this.labelX = labelX;
            this.controlX = controlX;
            this.baseLabelY = labelY;
        }

        public void renderLabel(
                net.minecraft.client.gui.Font font,
                GuiGraphicsExtractor graphics,
                int panelY,
                int mouseX,
                int mouseY) {
            int y = panelY + baseLabelY - (int) SwdConfigScreen.this.scrollPanel.scrollAmount();
            int labelWidth = controlX - labelX - 4;
            var lines = font.split(label, labelWidth);
            int height = lines.size() * font.lineHeight;
            y -= (height - font.lineHeight) / 2;
            for (int i = 0; i < lines.size(); i++) {
                graphics.text(font, lines.get(i), labelX, y + i * font.lineHeight, 0xFFFFFFFF);
            }

            int maxWidth = Math.min(font.width(label), labelWidth);
            int panelTop = SwdConfigScreen.this.scrollPanel.getY();
            int panelBottom = SwdConfigScreen.this.scrollPanel.getBottom();
            if (!tooltip.isEmpty()
                    && SwdConfigScreen.this.scrollPanel.isMouseOver(mouseX, mouseY)
                    && y + height > panelTop && y < panelBottom
                    && mouseX >= labelX && mouseX < labelX + maxWidth
                    && mouseY >= y && mouseY < y + height) {
                graphics.setComponentTooltipForNextFrame(font, tooltip, mouseX, mouseY);
            }
        }

        public abstract void addWidgets(ConfigScrollPanel panel);

        public abstract void updateWidgetPosition(int panelY, int scrollOffset);

        public abstract void applyToConfig();

        protected static boolean inside(double mouseX, double mouseY, int x, int y, int width, int height) {
            return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
        }
    }

    private final class StringSettingEntry extends SettingEntry {
        private final int fieldX;
        private final int baseFieldY;
        private final int fieldW;
        private final int fieldH;
        private final Supplier<String> getter;
        private final Consumer<String> setter;
        private EditBox editBox;
        private Button resetButton;

        private StringSettingEntry(Component label, List<Component> tooltip, int labelX, int labelY, int fieldX, int fieldY, int fieldW, int fieldH, Supplier<String> getter, Consumer<String> setter) {
            super(label, tooltip, labelX, labelY, fieldX);
            this.fieldX = fieldX;
            this.baseFieldY = fieldY;
            this.fieldW = fieldW;
            this.fieldH = fieldH;
            this.getter = getter;
            this.setter = setter;
        }

        @Override
        public void addWidgets(ConfigScrollPanel panel) {
            this.editBox = new EditBox(
                    SwdConfigScreen.this.font,
                    fieldX,
                    panel.getY() + baseFieldY,
                    fieldW,
                    fieldH,
                    Component.translatable("swd.screen.config.placeholder.world_name"));
            this.editBox.setMaxLength(128);
            this.editBox.setValue(getter.get());
            panel.addWidget(this.editBox);

            this.resetButton = Button.builder(
                            Component.translatable("swd.button.reset"),
                            button -> {
                                this.setValue("");
                            })
                    .pos(fieldX + fieldW + 10, panel.getY() + baseFieldY)
                    .width(60)
                    .build();

            panel.addWidget(this.resetButton);
        }

        @Override
        public void updateWidgetPosition(int panelY, int scrollOffset) {
            if (this.editBox != null) {
                this.editBox.setY(panelY + this.baseFieldY - scrollOffset);
            }
            if (this.resetButton != null) {
                this.resetButton.setY(panelY + this.baseFieldY - scrollOffset);
            }
        }

        @Override
        public void applyToConfig() {
            if (this.editBox != null) {
                setter.accept(this.editBox.getValue().trim());
            }
        }

        public void setValue(String value) {
            if (this.editBox != null) {
                this.editBox.setValue(value);
            }
        }
    }

    private final class BooleanSettingEntry extends SettingEntry {
        private final int checkboxX;
        private final int baseCheckboxY;
        private final BooleanSupplier getter;
        private final Consumer<Boolean> setter;
        private Checkbox checkbox;

        private BooleanSettingEntry(
                Component label, List<Component> tooltip,
                int labelX, int labelY,
                int checkboxX, int checkboxY,
                BooleanSupplier getter, Consumer<Boolean> setter) {
            super(label, tooltip, labelX, labelY, checkboxX);
            this.checkboxX = checkboxX;
            this.baseCheckboxY = checkboxY;
            this.getter = getter;
            this.setter = setter;
        }

        @Override
        public void addWidgets(ConfigScrollPanel panel) {
            this.checkbox = Checkbox.builder(Component.empty(), SwdConfigScreen.this.font)
                    .pos(checkboxX, panel.getY() + baseCheckboxY)
                    .selected(getter.getAsBoolean())
                    .build();
            panel.addWidget(this.checkbox);
        }

        @Override
        public void updateWidgetPosition(int panelY, int scrollOffset) {
            if (this.checkbox != null) {
                this.checkbox.setY(panelY + this.baseCheckboxY - scrollOffset);
            }
        }

        @Override
        public void applyToConfig() {
            if (this.checkbox != null) {
                setter.accept(this.checkbox.selected());
            }
        }
    }

    private final class EnumSettingEntry<T extends Enum<T>> extends SettingEntry {
        private final int buttonX;
        private final int baseButtonY;
        private final int buttonW;
        private final T[] values;
        private final java.util.function.Function<T, Component> valueName;
        private final java.util.function.Supplier<T> getter;
        private final java.util.function.Consumer<T> setter;
        private CycleButton<T> button;

        private EnumSettingEntry(Component label, List<Component> tooltip, int labelX, int labelY,
                                 int buttonX, int buttonY, int buttonW,
                                 Class<T> enumClass,
                                 java.util.function.Function<T, Component> valueName,
                                 java.util.function.Supplier<T> getter,
                                 java.util.function.Consumer<T> setter) {
            super(label, tooltip, labelX, labelY, buttonX);
            this.buttonX = buttonX;
            this.baseButtonY = buttonY;
            this.buttonW = buttonW;
            this.values = enumClass.getEnumConstants();
            this.valueName = valueName;
            this.getter = getter;
            this.setter = setter;
        }

        @Override
        public void addWidgets(ConfigScrollPanel panel) {
            this.button = CycleButton.builder(valueName, getter.get())
                    .withValues(values)
                    .displayOnlyValue()
                    .create(buttonX, panel.getY() + baseButtonY, buttonW, 20, Component.empty());
            panel.addWidget(this.button);
        }

        @Override
        public void updateWidgetPosition(int panelY, int scrollOffset) {
            if (this.button != null) {
                this.button.setY(panelY + this.baseButtonY - scrollOffset);
            }
        }

        @Override
        public void applyToConfig() {
            if (this.button != null) {
                setter.accept(this.button.getValue());
            }
        }
    }

    private final class ButtonSettingEntry extends SettingEntry {
        private final int buttonX;
        private final int baseButtonY;
        private final int buttonWidth;
        private final BooleanSupplier active;
        private final Runnable action;
        private Button button;

        private ButtonSettingEntry(int buttonX, int buttonY, int buttonWidth,
                                   BooleanSupplier active, Runnable action) {
            super(Component.empty(), List.of(), buttonX, buttonY, buttonX);
            this.buttonX = buttonX;
            this.baseButtonY = buttonY;
            this.buttonWidth = buttonWidth;
            this.active = active;
            this.action = action;
        }

        @Override
        public void addWidgets(ConfigScrollPanel panel) {
            this.button = Button.builder(
                            Component.translatable("swd.button.share_last_world"),
                            b -> this.action.run())
                    .pos(buttonX, panel.getY() + baseButtonY)
                    .width(buttonWidth)
                    .build();
            this.button.active = this.active.getAsBoolean();
            panel.addWidget(this.button);
        }

        @Override
        public void updateWidgetPosition(int panelY, int scrollOffset) {
            if (this.button != null) {
                this.button.setY(panelY + this.baseButtonY - scrollOffset);
                this.button.active = this.active.getAsBoolean();
            }
        }

        @Override
        public void applyToConfig() {
        }
    }

    private final class SaveDistanceSliderSettingEntry extends SettingEntry {
        private final int sliderX;
        private final int baseSliderY;
        private final int sliderW;
        private final java.util.function.IntSupplier getter;
        private final java.util.function.IntConsumer setter;
        private AbstractSliderButton slider;
        private int selectedValue;
        private Runnable refreshSliderMessage = () -> {};

        private SaveDistanceSliderSettingEntry(Component label, List<Component> tooltip,
                                               int labelX, int labelY, int sliderX, int sliderY, int sliderW,
                                               java.util.function.IntSupplier getter,
                                               java.util.function.IntConsumer setter) {
            super(label, tooltip, labelX, labelY, sliderX);
            this.sliderX = sliderX;
            this.baseSliderY = sliderY;
            this.sliderW = sliderW;
            this.getter = getter;
            this.setter = setter;
        }

        @Override
        public void addWidgets(ConfigScrollPanel panel) {
            int maxDistance = SwdConfig.RENDER_DISTANCE_SAVE_DISTANCE;
            int initialValue = Math.max(0, Math.min(maxDistance, getter.getAsInt()));
            this.selectedValue = initialValue;
            this.slider = new AbstractSliderButton(sliderX, panel.getY() + baseSliderY,
                    sliderW, 20, Component.empty(), initialValue / (double) maxDistance) {
                {
                    SaveDistanceSliderSettingEntry.this.refreshSliderMessage = this::updateMessage;
                }

                private int selectedDistance() {
                    return (int) Math.round(this.value * maxDistance);
                }

                @Override
                protected void updateMessage() {
                    int distance = selectedDistance();
                    this.value = distance / (double) maxDistance;
                    if (distance >= maxDistance) {
                        this.setMessage(Component.translatable("swd.screen.config.save_distance.render_distance"));
                    } else {
                        this.setMessage(Component.translatable(
                                distance == 1 ? "swd.screen.config.save_distance.chunk"
                                        : "swd.screen.config.save_distance.chunks",
                                distance));
                    }
                }

                @Override
                protected void applyValue() {
                    SaveDistanceSliderSettingEntry.this.selectedValue = selectedDistance();
                }
            };
            this.refreshSliderMessage.run();
            panel.addWidget(this.slider);
        }

        @Override
        public void updateWidgetPosition(int panelY, int scrollOffset) {
            if (this.slider != null) {
                this.slider.setY(panelY + this.baseSliderY - scrollOffset);
            }
        }

        @Override
        public void applyToConfig() {
            if (this.slider != null) {
                setter.accept(this.selectedValue);
            }
        }
    }

    private final class IntegerSliderSettingEntry extends SettingEntry {
        private final int sliderX;
        private final int baseSliderY;
        private final int sliderW;
        private final java.util.function.IntSupplier getter;
        private final java.util.function.IntConsumer setter;
        private AbstractSliderButton slider;
        private int selectedValue;
        private Runnable refreshSliderMessage = () -> {};

        private IntegerSliderSettingEntry(Component label, List<Component> tooltip,
                                           int labelX, int labelY, int sliderX, int sliderY, int sliderW,
                                           java.util.function.IntSupplier getter,
                                           java.util.function.IntConsumer setter) {
            super(label, tooltip, labelX, labelY, sliderX);
            this.sliderX = sliderX;
            this.baseSliderY = sliderY;
            this.sliderW = sliderW;
            this.getter = getter;
            this.setter = setter;
        }

        @Override
        public void addWidgets(ConfigScrollPanel panel) {
            int initialValue = Math.max(0, Math.min(5, getter.getAsInt()));
            this.selectedValue = initialValue;
            this.slider = new AbstractSliderButton(sliderX, panel.getY() + baseSliderY,
                    sliderW, 20, Component.empty(), initialValue / 5.0) {
                {
                    IntegerSliderSettingEntry.this.refreshSliderMessage = this::updateMessage;
                }

                private int selectedValue() {
                    return (int) Math.round(this.value * 5.0);
                }

                @Override
                protected void updateMessage() {
                    this.value = selectedValue() / 5.0;
                    int seconds = selectedValue();
                    this.setMessage(seconds == 0 ? net.minecraft.network.chat.CommonComponents.OPTION_OFF : Component.literal(seconds + " s"));
                }

                @Override
                protected void applyValue() {
                    IntegerSliderSettingEntry.this.selectedValue = selectedValue();
                }
            };
            this.refreshSliderMessage.run();
            panel.addWidget(this.slider);
        }

        @Override
        public void updateWidgetPosition(int panelY, int scrollOffset) {
            if (this.slider != null) {
                this.slider.setY(panelY + this.baseSliderY - scrollOffset);
            }
        }

        @Override
        public void applyToConfig() {
            if (this.slider != null) {
                setter.accept(this.selectedValue);
            }
        }
    }
}
