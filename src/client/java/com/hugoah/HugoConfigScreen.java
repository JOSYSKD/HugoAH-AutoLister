package com.hugoah;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * In-Game-Editor für den Hugo-AH-AutoLister (öffnet mit Rechter Umschalttaste).
 *
 * Hier stellt man ein:
 *  - das Tick-Delay (Pause zwischen den Schritten),
 *  - die Schritt-Abfolge: Typ je Schritt (Befehl/Chat/Klick/Amboss-Preis/Warten),
 *    der Wert dazu, sowie Reihenfolge (hoch/runter) und Löschen.
 *
 * Hinweis: Sehr viele Schritte können unten aus dem Bild laufen (v1 ohne Scrollen).
 */
public class HugoConfigScreen extends Screen {

	private final Screen parent;
	private final HugoConfig config;

	private static final int ROW_H = 24;

	public HugoConfigScreen(Screen parent, HugoConfig config) {
		super(Component.literal("Hugo AH — Konfiguration"));
		this.parent = parent;
		this.config = config;
	}

	@Override
	protected void init() {
		int cx = this.width / 2;
		int left = cx - 250;

		// --- Tick-Delay ---
		EditBox delayBox = new EditBox(this.font, left, 42, 60, 18, Component.literal("Tick-Delay"));
		delayBox.setMaxLength(6);
		delayBox.setValue(String.valueOf(config.delayTicks));
		delayBox.setResponder(s -> {
			try {
				config.delayTicks = Math.max(1, Integer.parseInt(s.trim()));
			} catch (NumberFormatException ignored) { /* leeres/ungültiges Feld ignorieren */ }
		});
		addRenderableWidget(delayBox);

		// --- Schritt-Zeilen ---
		int listTop = 78;
		for (int i = 0; i < config.steps.size(); i++) {
			final int idx = i;
			final HugoConfig.Step step = config.steps.get(i);
			int ry = listTop + i * ROW_H;

			// Typ-Button: klicken schaltet den Typ zyklisch weiter
			addRenderableWidget(Button.builder(Component.literal(typeLabel(step.type)), b -> {
				step.type = cycle(step.type);
				rebuildWidgets();
			}).bounds(left, ry, 96, 20).build());

			// Wert-Eingabefeld
			EditBox valBox = new EditBox(this.font, left + 100, ry + 1, 286, 18, Component.literal("Wert"));
			valBox.setMaxLength(256);
			valBox.setValue(step.value == null ? "" : step.value);
			valBox.setResponder(s -> step.value = s);
			addRenderableWidget(valBox);

			// Hoch / Runter / Löschen
			addRenderableWidget(Button.builder(Component.literal("▲"), b -> move(idx, -1))
					.bounds(left + 392, ry, 20, 20).build());
			addRenderableWidget(Button.builder(Component.literal("▼"), b -> move(idx, 1))
					.bounds(left + 414, ry, 20, 20).build());
			addRenderableWidget(Button.builder(Component.literal("✖"), b -> {
				config.steps.remove(idx);
				rebuildWidgets();
			}).bounds(left + 436, ry, 20, 20).build());
		}

		int bottom = listTop + config.steps.size() * ROW_H + 10;

		addRenderableWidget(Button.builder(Component.literal("+ Schritt"), b -> {
			config.steps.add(new HugoConfig.Step(HugoConfig.StepType.COMMAND, ""));
			rebuildWidgets();
		}).bounds(left, bottom, 120, 20).build());

		addRenderableWidget(Button.builder(Component.literal("Speichern & Schließen"), b -> {
			config.save();
			onClose();
		}).bounds(left + 130, bottom, 180, 20).build());
	}

	private void move(int idx, int dir) {
		int j = idx + dir;
		if (j < 0 || j >= config.steps.size()) return;
		HugoConfig.Step tmp = config.steps.get(idx);
		config.steps.set(idx, config.steps.get(j));
		config.steps.set(j, tmp);
		rebuildWidgets();
	}

	private static String typeLabel(HugoConfig.StepType t) {
		return switch (t) {
			case COMMAND -> "Befehl";
			case CHAT -> "Chat";
			case CLICK -> "Klick";
			case SELECT -> "Item wählen";
			case ANVIL -> "Amboss-Preis";
			case WAIT -> "Warten";
		};
	}

	private static HugoConfig.StepType cycle(HugoConfig.StepType t) {
		HugoConfig.StepType[] v = HugoConfig.StepType.values();
		return v[(t.ordinal() + 1) % v.length];
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		this.renderBackground(g, mouseX, mouseY, partialTick);
		super.render(g, mouseX, mouseY, partialTick);

		int left = this.width / 2 - 250;
		g.drawCenteredString(this.font, this.title, this.width / 2, 16, 0xFFFFFF);
		g.drawString(this.font, "Tick-Delay (Pause zwischen den Schritten):", left, 30, 0xA0C0FF);
		g.drawString(this.font,
				"Platzhalter: {price} = Preis, {slot} = Slot des aktuellen Items  |  Klick-Wert: \"slot taste\" (0=links, 1=rechts)",
				left, this.height - 22, 0x808080);
	}

	@Override
	public void onClose() {
		config.save();
		this.minecraft.setScreen(parent);
	}
}
