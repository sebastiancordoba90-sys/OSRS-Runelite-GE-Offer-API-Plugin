package com.geofferapi;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import net.runelite.api.GrandExchangeOfferState;
import org.junit.Test;

/** Every RuneLite offer state maps to the documented type and status. */
public class OfferStateTest
{
	@Test
	public void typeAndStatusCoverEveryState()
	{
		for (GrandExchangeOfferState s : GrandExchangeOfferState.values())
		{
			assertNotNull(s.name(), GeOfferApiPlugin.status(s));
		}
		assertEquals("buy", GeOfferApiPlugin.type(GrandExchangeOfferState.BUYING));
		assertEquals("buy", GeOfferApiPlugin.type(GrandExchangeOfferState.BOUGHT));
		assertEquals("buy", GeOfferApiPlugin.type(GrandExchangeOfferState.CANCELLED_BUY));
		assertEquals("sell", GeOfferApiPlugin.type(GrandExchangeOfferState.SELLING));
		assertEquals("sell", GeOfferApiPlugin.type(GrandExchangeOfferState.SOLD));
		assertEquals("sell", GeOfferApiPlugin.type(GrandExchangeOfferState.CANCELLED_SELL));
		assertEquals(null, GeOfferApiPlugin.type(GrandExchangeOfferState.EMPTY));
		assertEquals("active", GeOfferApiPlugin.status(GrandExchangeOfferState.BUYING));
		assertEquals("active", GeOfferApiPlugin.status(GrandExchangeOfferState.SELLING));
		assertEquals("completed", GeOfferApiPlugin.status(GrandExchangeOfferState.BOUGHT));
		assertEquals("completed", GeOfferApiPlugin.status(GrandExchangeOfferState.SOLD));
		assertEquals("cancelled", GeOfferApiPlugin.status(GrandExchangeOfferState.CANCELLED_BUY));
		assertEquals("cancelled", GeOfferApiPlugin.status(GrandExchangeOfferState.CANCELLED_SELL));
		assertEquals("empty", GeOfferApiPlugin.status(GrandExchangeOfferState.EMPTY));
	}
}
