package com.geofferapi;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.StandardCopyOption;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.GrandExchangeOffer;
import net.runelite.api.GrandExchangeOfferState;
import net.runelite.api.Item;
import net.runelite.api.ItemContainer;
import net.runelite.api.Player;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GrandExchangeOfferChanged;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.game.ItemManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.task.Schedule;
import net.runelite.client.util.Filepath;

/**
 * Publishes your 8 Grand Exchange offers, a journal of recent offer changes and your coin totals as a JSON file in this
 * plugin's data folder (~/.runelite/plugin-data/osrs-runelite-ge-offer-api/offers.json), for other programs on your
 * computer to read.
 * The format is documented in the README. It only listens to events: it never clicks, types, opens or confirms
 * anything, and sends nothing over the network.
 */
@Slf4j
@PluginDescriptor(
	name = "OSRS Runelite GE Offer API Plugin",
	description = "Publishes your GE offers and coin totals as a local JSON file that other programs can read",
	tags = {"grand exchange", "ge", "offers", "api", "json", "export"},
	internalName = "osrs-runelite-ge-offer-api"
)
public class GeOfferApiPlugin extends Plugin
{
	static final String SCHEMA = "osrs-ge-offer-api";
	static final int VERSION = 1;
	private static final int SLOTS = 8;
	private static final int MAX_EVENTS = 100;   // Offer changes kept so a reader can catch up on ones it missed

	@Inject private Client client;
	@Inject private ClientThread clientThread;
	@Inject private ItemManager itemManager;
	@Inject private Gson gson;

	@SuppressWarnings("unchecked")
	private final Map<String, Object>[] offers = (Map<String, Object>[]) new Map[SLOTS];
	private Long inventoryCoins, bankCoins;
	private final Deque<Map<String, Object>> events = new ArrayDeque<>();
	private long seq;
	private ExecutorService writer;
	private Filepath out, tmp;

	private Gson jsonOut;   // The client's Gson, but keeping nulls so every documented field is always present

	@Override
	protected void startUp()
	{
		jsonOut = gson.newBuilder().serializeNulls().create();
		writer = Executors.newSingleThreadExecutor();
		writer.submit(() ->
		{
			try
			{
				Filepath dir = getPluginDirectory();
				dir.createDirectories();
				out = dir.joinSegment("offers.json");
				tmp = dir.joinSegment("offers.json.tmp");
			}
			catch (IOException ex)
			{
				log.warn("GE Offer API: no data folder", ex);
			}
			List<Map<String, Object>> old = loadEvents();
			// When turned on mid-session, read the current offers instead of waiting for the next change
			clientThread.invokeLater(() ->
			{
				events.clear();
				events.addAll(old);
				seq = 0;
				for (Map<String, Object> ev : old) seq = Math.max(seq, ((Number) ev.get("seq")).longValue());
				if (client.getGameState() == GameState.LOGGED_IN)
				{
					GrandExchangeOffer[] cur = client.getGrandExchangeOffers();
					for (int i = 0; cur != null && i < Math.min(SLOTS, cur.length); i++)
					{
						if (cur[i] != null) offers[i] = offer(i, cur[i]);
					}
				}
				write();
			});
		});
	}

	@Override
	protected void shutDown()
	{
		writer.shutdown();
	}

	@Subscribe
	public void onGrandExchangeOfferChanged(GrandExchangeOfferChanged e)
	{
		if (e.getSlot() < 0 || e.getSlot() >= SLOTS) return;
		offers[e.getSlot()] = offer(e.getSlot(), e.getOffer());
		// Every change is journaled: an offer can finish and be collected between two reads of the file
		Map<String, Object> ev = new LinkedHashMap<>();
		ev.put("seq", ++seq);
		ev.put("time", System.currentTimeMillis());
		ev.put("accountHash", client.getAccountHash());
		ev.putAll(offers[e.getSlot()]);
		events.addLast(ev);
		while (events.size() > MAX_EVENTS) events.removeFirst();
		write();
	}

	@Subscribe
	public void onItemContainerChanged(ItemContainerChanged e)
	{
		Long before;
		if (e.getContainerId() == InventoryID.INV)
		{
			before = inventoryCoins;
			inventoryCoins = coins(e.getItemContainer());
			if (Objects.equals(before, inventoryCoins)) return;   // Only coin changes are written
		}
		else if (e.getContainerId() == InventoryID.BANK)
		{
			before = bankCoins;
			bankCoins = coins(e.getItemContainer());
			if (Objects.equals(before, bankCoins)) return;
		}
		else return;
		write();
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged e)
	{
		if (e.getGameState() == GameState.LOGIN_SCREEN)
		{
			// Offers are resent on the next login; don't keep showing the last account's
			for (int i = 0; i < SLOTS; i++) offers[i] = null;
			inventoryCoins = null;
			bankCoins = null;
			write();
		}
	}

	/** Heartbeat so a reader can tell "connected, nothing changed" from "RuneLite closed". */
	@Schedule(period = 30, unit = ChronoUnit.SECONDS)
	public void heartbeat()
	{
		clientThread.invokeLater(this::write);
	}

	/** The journal from the last run, so changes a reader hadn't seen yet aren't lost. Background thread. */
	private List<Map<String, Object>> loadEvents()
	{
		List<Map<String, Object>> list = new ArrayList<>();
		if (out == null || !out.isFile()) return list;
		try (Reader r = out.openReader())
		{
			Map<String, Object> old = gson.fromJson(r, new TypeToken<Map<String, Object>>(){}.getType());
			if (old == null || !SCHEMA.equals(old.get("schema"))) return list;
			Object evs = old.get("events");
			if (!(evs instanceof List)) return list;
			for (Object o : (List<?>) evs)
			{
				if (!(o instanceof Map)) continue;
				@SuppressWarnings("unchecked") Map<String, Object> ev = new LinkedHashMap<>((Map<String, Object>) o);
				for (Map.Entry<String, Object> kv : ev.entrySet())
				{
					if (kv.getValue() instanceof Number) kv.setValue(((Number) kv.getValue()).longValue());   // Gson reads doubles
				}
				if (ev.get("seq") instanceof Number) list.add(ev);
			}
			while (list.size() > MAX_EVENTS) list.remove(0);
		}
		catch (Exception ex)
		{
			log.debug("GE Offer API: no earlier offer journal to carry over", ex);
		}
		return list;
	}

	/** One GE slot as the API shows it. Client thread (item names come from the cache). */
	private Map<String, Object> offer(int slot, GrandExchangeOffer o)
	{
		GrandExchangeOfferState state = o.getState() == null ? GrandExchangeOfferState.EMPTY : o.getState();
		boolean empty = state == GrandExchangeOfferState.EMPTY;
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("slot", slot);
		m.put("state", state.name());
		m.put("type", type(state));
		m.put("status", status(state));
		m.put("itemId", empty ? null : o.getItemId());
		m.put("itemName", empty ? null : itemManager.getItemComposition(o.getItemId()).getName());
		m.put("price", o.getPrice());
		m.put("quantity", o.getTotalQuantity());
		m.put("filled", o.getQuantitySold());
		m.put("spent", o.getSpent());
		return m;
	}

	/** "buy", "sell", or null for an empty slot. */
	static String type(GrandExchangeOfferState s)
	{
		switch (s)
		{
			case BUYING: case BOUGHT: case CANCELLED_BUY: return "buy";
			case SELLING: case SOLD: case CANCELLED_SELL: return "sell";
			default: return null;
		}
	}

	/** "empty", "active", "completed" or "cancelled". */
	static String status(GrandExchangeOfferState s)
	{
		switch (s)
		{
			case BUYING: case SELLING: return "active";
			case BOUGHT: case SOLD: return "completed";
			case CANCELLED_BUY: case CANCELLED_SELL: return "cancelled";
			default: return "empty";
		}
	}

	/** Coins plus platinum tokens (1,000 coins each). */
	static long coins(ItemContainer c)
	{
		long total = 0;
		if (c == null) return 0;
		for (Item it : c.getItems())
		{
			if (it.getId() == ItemID.COINS) total += it.getQuantity();
			else if (it.getId() == ItemID.PLATINUM) total += 1000L * it.getQuantity();
		}
		return total;
	}

	/** Must run on the client thread (reads the player); the file write happens on the background thread. */
	private void write()
	{
		boolean loggedIn = client.getGameState() == GameState.LOGGED_IN;
		Player p = client.getLocalPlayer();
		Map<String, Object> doc = new LinkedHashMap<>();
		doc.put("schema", SCHEMA);
		doc.put("version", VERSION);
		doc.put("updatedAt", System.currentTimeMillis());
		doc.put("loggedIn", loggedIn);
		Map<String, Object> account = null;
		if (loggedIn)
		{
			account = new LinkedHashMap<>();
			account.put("hash", client.getAccountHash());
			account.put("name", p == null ? null : p.getName());
		}
		doc.put("account", account);
		Map<String, Object> coins = new LinkedHashMap<>();
		coins.put("inventory", inventoryCoins);
		coins.put("bank", bankCoins);
		doc.put("coins", coins);
		Object[] list = new Object[SLOTS];
		for (int i = 0; i < SLOTS; i++) list[i] = offers[i] == null ? null : new LinkedHashMap<>(offers[i]);
		doc.put("offers", list);
		List<Map<String, Object>> evs = new ArrayList<>();
		for (Map<String, Object> ev : events) evs.add(new LinkedHashMap<>(ev));
		doc.put("events", evs);
		final String json = jsonOut.toJson(doc);
		if (writer == null || writer.isShutdown()) return;
		writer.submit(() ->
		{
			if (out == null) return;
			try
			{
				tmp.write(json.getBytes(StandardCharsets.UTF_8));
				tmp.moveTo(out, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			}
			catch (IOException ex)
			{
				log.warn("GE Offer API could not write {}", out, ex);
			}
		});
	}
}
