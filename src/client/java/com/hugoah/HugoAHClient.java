package com.hugoah;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundRenameItemPacket;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Hugo AH AutoLister – listet konfigurierte Items automatisch im Auktionshaus.
 *
 * Tasten:
 *   ]  (RIGHT_BRACKET)   – Auto-Listen starten/stoppen
 *   Rechte Umschalttaste – Editor öffnen (Schritte + Tick-Delay)
 *   \  (BACKSLASH)       – Slot-Scanner: schreibt die Slot-Nummern + Items des
 *                          gerade offenen Menüs in den Chat (auch im offenen Menü).
 *
 * Ablauf: Der Bot durchsucht das ganze Hauptinventar nach passenden Items
 * (siehe {@link HugoConfig#items}) und spielt für jedes die konfigurierte
 * Schritt-Abfolge ({@link HugoConfig#steps}) mit dem eingestellten Tick-Delay ab.
 */
public class HugoAHClient implements ClientModInitializer {

	private HugoConfig config;
	private KeyMapping listKey;   // startet/stoppt das Auto-Listen
	private KeyMapping configKey; // öffnet den Editor

	// Ablauf-Status
	private final Deque<Integer> itemQueue = new ArrayDeque<>(); // Inventar-Slots (0..35)
	private long currentPrice = 0;     // Preis des aktuell bearbeiteten Items
	private int currentSlot = -1;      // Inventar-Index des aktuellen Items
	private String currentItemId = null; // Item-ID des aktuellen Items (für SELECT)
	private int stepIndex = 0;         // Position in der Schritt-Abfolge
	private int cooldown = 0;          // Ticks bis zum nächsten Schritt
	private boolean running = false;

	private boolean scanKeyWasDown = false; // Flankenerkennung für den Slot-Scanner

	@Override
	public void onInitializeClient() {
		config = HugoConfig.load();

		listKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.hugoah.list", InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_RIGHT_BRACKET, KeyMapping.Category.MISC));
		configKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.hugoah.config", InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_RIGHT_SHIFT, KeyMapping.Category.MISC));

		ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
	}

	private void onTick(Minecraft mc) {
		// Editor öffnen
		while (configKey.consumeClick()) {
			if (mc.player != null) mc.setScreen(new HugoConfigScreen(mc.screen, config));
		}

		// Slot-Scanner: rohes Tasten-Polling, damit es AUCH im offenen Menü funktioniert
		// (normale Keybinds lösen bei offenem Screen nicht aus).
		boolean scanDown = InputConstants.isKeyDown(mc.getWindow(), GLFW.GLFW_KEY_BACKSLASH);
		if (scanDown && !scanKeyWasDown && mc.player != null) scanContainer(mc);
		scanKeyWasDown = scanDown;

		if (mc.player == null || mc.level == null) return;

		// Auto-Listen starten/stoppen
		while (listKey.consumeClick()) {
			if (running) stop(mc, "Abgebrochen.");
			else start(mc);
		}

		if (!running) return;
		if (config.steps.isEmpty()) { stop(mc, "Keine Schritte konfiguriert — Rechte Umschalt öffnet den Editor."); return; }
		if (cooldown > 0) { cooldown--; return; }

		// Abfolge für das aktuelle Item fertig? -> nächstes Item holen
		if (stepIndex >= config.steps.size()) {
			if (!nextItem(mc)) {
				closeMenu(mc); // am Ende zurück in die Spielansicht (man landet sonst im AH-Menü)
				stop(mc, "Fertig — alle passenden Items abgearbeitet.");
				return;
			}
		}

		HugoConfig.Step step = config.steps.get(stepIndex);
		stepIndex++;
		int extraWait = executeStep(mc, step);
		cooldown = Math.max(1, config.delayTicks) + extraWait;
	}

	// --------------------------------- Steuerung ---------------------------------

	private void start(Minecraft mc) {
		itemQueue.clear();
		Inventory inv = mc.player.getInventory();
		for (int i = 0; i < 36; i++) { // gesamtes Hauptinventar inkl. Hotbar
			if (matchItem(inv.getItem(i)) != null) itemQueue.add(i);
		}
		if (itemQueue.isEmpty()) { msg(mc, "§eKeine passenden Items im Inventar gefunden."); return; }
		running = true;
		cooldown = 0;
		stepIndex = config.steps.size(); // erzwingt das Holen des ersten Items im nächsten Tick
		msg(mc, "§aStarte Auto-Listen: §f" + itemQueue.size() + "§a Item(s). Taste nochmal = Stop.");
	}

	private void stop(Minecraft mc, String why) {
		running = false;
		itemQueue.clear();
		stepIndex = 0;
		msg(mc, "§e" + why);
	}

	/** Holt das nächste passende Item aus der Warteschlange und setzt Preis/Slot/ID. */
	private boolean nextItem(Minecraft mc) {
		while (!itemQueue.isEmpty()) {
			int slot = itemQueue.poll();
			ItemStack stack = mc.player.getInventory().getItem(slot);
			HugoConfig.Item e = matchItem(stack);
			if (e == null) continue; // Item hat sich verschoben -> überspringen
			currentSlot = slot;
			currentPrice = e.price;
			currentItemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
			stepIndex = 0;
			msg(mc, "§7Liste §f" + stack.getHoverName().getString() + " §7für §a" + e.price);
			return true;
		}
		return false;
	}

	/** Führt einen Schritt aus und liefert zusätzliche Wartezeit in Ticks (für WAIT). */
	private int executeStep(Minecraft mc, HugoConfig.Step step) {
		LocalPlayer p = mc.player;
		if (p == null || p.connection == null) return 0;
		String val = step.value == null ? "" : step.value;

		switch (step.type) {
			case COMMAND -> p.connection.sendCommand(subst(val));
			case CHAT -> p.connection.sendChat(subst(val));
			case ANVIL -> p.connection.send(new ServerboundRenameItemPacket(subst(val)));
			case WAIT -> { return parseInt(val, 20); }
			case CLICK -> {
				String[] parts = subst(val).trim().split("\\s+");
				int slot = parts.length > 0 ? parseInt(parts[0], 0) : 0;
				int button = parts.length > 1 ? parseInt(parts[1], 0) : 0;
				clickSlot(mc, slot, button);
			}
			case SELECT -> selectCurrentItem(mc);
		}
		return 0;
	}

	/**
	 * Sucht das aktuell zu listende Item im offenen Menü (Spielerinventar-Teil) und
	 * klickt es einmal an (normaler Linksklick reicht – Hugo legt es dann ins Menü).
	 */
	private void selectCurrentItem(Minecraft mc) {
		LocalPlayer p = mc.player;
		if (p == null || currentItemId == null || p.containerMenu == null) return;
		for (Slot s : p.containerMenu.slots) {
			if (s.container instanceof Inventory && s.hasItem()) {
				String id = BuiltInRegistries.ITEM.getKey(s.getItem().getItem()).toString();
				if (id.equalsIgnoreCase(currentItemId)) {
					click(mc, s.index, 0, ClickType.PICKUP); // normaler Linksklick
					return;
				}
			}
		}
		msg(mc, "§cSELECT: aktuelles Item nicht im offenen Menü gefunden.");
	}

	private void clickSlot(Minecraft mc, int slot, int button) {
		click(mc, slot, button, ClickType.PICKUP);
	}

	private void click(Minecraft mc, int slot, int button, ClickType type) {
		LocalPlayer p = mc.player;
		if (p == null || mc.gameMode == null || p.containerMenu == null) return;
		mc.gameMode.handleInventoryMouseClick(p.containerMenu.containerId, slot, button, type, p);
	}

	/** Schließt ein offenes Container-Menü serverseitig korrekt und kehrt zur Spielansicht zurück. */
	private void closeMenu(Minecraft mc) {
		LocalPlayer p = mc.player;
		if (p != null && p.containerMenu != p.inventoryMenu) p.closeContainer();
		mc.setScreen(null);
	}

	// --------------------------------- Slot-Scanner ---------------------------------

	/** Schreibt die Container-Slots (Buttons) des gerade offenen Menüs in den Chat. */
	private void scanContainer(Minecraft mc) {
		LocalPlayer p = mc.player;
		if (p == null || p.containerMenu == null || p.containerMenu == p.inventoryMenu) {
			msg(mc, "§eSlot-Scan: Es ist kein Menü offen.");
			return;
		}
		String title = mc.screen != null ? mc.screen.getTitle().getString() : "Menü";
		msg(mc, "§b— Slot-Scan: §f" + title + " §b—");
		int shown = 0;
		for (Slot s : p.containerMenu.slots) {
			if (s.container instanceof Inventory) continue; // Spielerinventar überspringen
			if (!s.hasItem()) continue;                     // leere Deko-Slots überspringen
			ItemStack st = s.getItem();
			String id = BuiltInRegistries.ITEM.getKey(st.getItem()).toString();
			msg(mc, "§7Slot §a" + s.index + " §7= §f" + id + (st.getCount() > 1 ? " §7x" + st.getCount() : ""));
			shown++;
		}
		if (shown == 0) msg(mc, "§7(keine Button-Slots mit Item gefunden)");
	}

	// --------------------------------- Hilfen ---------------------------------

	/** Ersetzt Platzhalter im Wert eines Schritts. */
	private String subst(String s) {
		return s.replace("{price}", String.valueOf(currentPrice))
				.replace("{slot}", String.valueOf(menuSlot(currentSlot)));
	}

	/**
	 * Inventar-Index (0..35) -> Slot-Nummer im EIGENEN Inventar-Menü.
	 * Hotbar 0..8 liegt dort auf 36..44, der Rest (9..35) bleibt gleich.
	 * Hinweis: Bei fremden Container-Menüs (Plugin-GUI) sind die Slot-Nummern anders –
	 * dafür gibt es SELECT (findet das Item selbst) bzw. den Slot-Scanner.
	 */
	private int menuSlot(int invIndex) {
		if (invIndex < 0) return -1;
		return invIndex <= 8 ? invIndex + 36 : invIndex;
	}

	private HugoConfig.Item matchItem(ItemStack s) {
		if (s == null || s.isEmpty()) return null;
		String id = BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
		for (HugoConfig.Item e : config.items) {
			if (e.item != null && e.item.equalsIgnoreCase(id)) return e;
		}
		return null;
	}

	private static int parseInt(String s, int fallback) {
		try { return Integer.parseInt(s.trim()); } catch (NumberFormatException ex) { return fallback; }
	}

	private void msg(Minecraft mc, String text) {
		if (mc.player != null) mc.player.displayClientMessage(Component.literal("§6[HugoAH] §r" + text), false);
	}
}
