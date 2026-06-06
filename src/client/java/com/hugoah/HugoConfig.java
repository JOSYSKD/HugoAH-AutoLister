package com.hugoah;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Konfiguration des Hugo-AH-AutoListers.
 *
 * Enthält die Item-Liste (welche Items zu welchem Preis), das Tick-Delay
 * (Pause zwischen den Schritten) und die frei konfigurierbare Schritt-Abfolge
 * ("Makro"), die der Bot pro passendem Item abspielt. Wird über den Editor
 * (Rechte Umschalttaste) bearbeitet und als ~/.minecraft/config/hugo-ah.json
 * gespeichert.
 */
public class HugoConfig {

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	/** Pause zwischen zwei Schritten in Ticks (20 Ticks = 1 Sekunde). */
	public int delayTicks = 12;

	/** Welche Items zu welchem Preis gelistet werden. Das ganze Hauptinventar wird durchsucht. */
	public List<Item> items = new ArrayList<>(List.of(
			new Item("minecraft:diamond", 1000),
			new Item("minecraft:netherite_ingot", 25000)
	));

	/**
	 * Die Schritt-Abfolge, die der Bot je passendem Item der Reihe nach abspielt.
	 * Vorbelegt mit dem Hugo-SMP-Ablauf als Vorlage – die Slot-Nummern bei CLICK
	 * (markiert mit "Scan!") muss man mit dem Slot-Scanner (Taste \) prüfen und anpassen.
	 */
	public List<Step> steps = new ArrayList<>(List.of(
			new Step(StepType.COMMAND, "ah"),      // 1. Auktionshaus öffnen
			new Step(StepType.WAIT,    "15"),
			new Step(StepType.CLICK,   "54 0"),    // 2. grünes "+"
			new Step(StepType.WAIT,    "15"),
			new Step(StepType.SELECT,  ""),        // 3. Item anklicken (legt es ins Auswahl-Menü)
			new Step(StepType.WAIT,    "10"),
			new Step(StepType.CLICK,   "7 0"),     // 4. grünes "S = Preis festlegen" -> Amboss
			new Step(StepType.WAIT,    "15"),
			new Step(StepType.ANVIL,   "{price}"), // 5. Preis ins Amboss-Feld tippen
			new Step(StepType.WAIT,    "10"),
			new Step(StepType.CLICK,   "3 0"),     // 6. Amboss-Ausgabe (Slot 3)
			new Step(StepType.WAIT,    "15"),
			new Step(StepType.CLICK,   "7 0")      // 7. grünes "✓ = BESTÄTIGEN"
	));

	/** Art eines Schritts. Der genaue Sinn von {@link Step#value} hängt vom Typ ab. */
	public enum StepType {
		COMMAND, // /Befehl senden. value = Befehl OHNE Slash. {price}/{slot} erlaubt.
		CHAT,    // Chat-Nachricht senden. value = Text. {price}/{slot} erlaubt.
		CLICK,   // Menü-Slot anklicken. value = "slot taste" (taste 0=links, 1=rechts). {slot} erlaubt.
		SELECT,  // Das aktuell zu listende Item im offenen Menü suchen und anklicken. value = ignoriert.
		ANVIL,   // Text ins offene Amboss-Namensfeld tippen. value = Text. {price} erlaubt.
		WAIT     // Zusätzliche Pause. value = Anzahl Ticks.
	}

	public static class Step {
		public StepType type;
		public String value;
		public Step() {}
		public Step(StepType type, String value) { this.type = type; this.value = value; }
	}

	public static class Item {
		public String item;
		public long price;
		public Item() {}
		public Item(String item, long price) { this.item = item; this.price = price; }
	}

	// ----------------------------- Laden / Speichern -----------------------------

	private static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("hugo-ah.json");
	}

	public static HugoConfig load() {
		HugoConfig c = null;
		try {
			Path f = file();
			if (Files.exists(f)) {
				try (Reader r = Files.newBufferedReader(f)) {
					c = GSON.fromJson(r, HugoConfig.class);
				}
			}
		} catch (Exception ex) {
			ex.printStackTrace();
		}
		if (c == null) c = new HugoConfig();
		c.sanitize();
		c.save(); // Datei immer auf das aktuelle Schema bringen
		return c;
	}

	public void save() {
		try (Writer w = Files.newBufferedWriter(file())) {
			GSON.toJson(this, w);
		} catch (Exception ex) {
			ex.printStackTrace();
		}
	}

	/** Defensiv gegen Null-Felder/kaputte Einträge nach dem Laden. */
	private void sanitize() {
		if (delayTicks < 1) delayTicks = 1;
		if (items == null) items = new ArrayList<>();
		if (steps == null) steps = new ArrayList<>();
		for (Step s : steps) {
			if (s.type == null) s.type = StepType.COMMAND;
			if (s.value == null) s.value = "";
		}
	}
}
