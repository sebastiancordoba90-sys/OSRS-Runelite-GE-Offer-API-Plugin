package com.geofferapi;

import net.runelite.client.RuneLite;
import net.runelite.client.externalplugins.ExternalPluginManager;

/** Starts a RuneLite developer client with the plugin built in (gradlew run). */
public class GeOfferApiLauncher
{
	public static void main(String[] args) throws Exception
	{
		ExternalPluginManager.loadBuiltin(GeOfferApiPlugin.class);
		RuneLite.main(args);
	}
}
