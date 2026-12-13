package com.vladmarica.betterpingdisplay.test;

import com.vladmarica.betterpingdisplay.BetterPingDisplayMod;
import com.vladmarica.betterpingdisplay.Config;
import com.vladmarica.betterpingdisplay.hud.PingColors;
import com.vladmarica.betterpingdisplay.integ.YaclConfigScreenFactory;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.multiplayer.PlayerInfo;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Path;

/**
 * Opens the player list with a forced latency and checks that the ping number is drawn in its
 * auto color next to the vanilla bars. Also opens the YACL config screen.
 */
public class BetterPingDisplayClientTest implements FabricClientGameTest {
	private static final int[] LATENCIES = {42, 230, 780};

	@Override
	public void runTest(ClientGameTestContext context) {
		check(Config.isValidFormat("%dms") && Config.isValidFormat("Ping: %d"), "valid ping formats are accepted");
		check(!Config.isValidFormat("%d %d") && !Config.isValidFormat("%d%") && !Config.isValidFormat("ms"),
				"ping formats that would throw while drawing the player list are rejected");
		try (TestSingleplayerContext sp = context.worldBuilder().adjustSettings(s -> s.setAllowCommands(true)).create()) {
			sp.getConnection().waitForChunksRender();
			sp.getServer().runCommand("time set noon");
			sp.getServer().runCommand("gamerule advance_time false");
			// In singleplayer the list only shows when a list objective is set.
			sp.getServer().runCommand("scoreboard objectives add bpd_test dummy");
			sp.getServer().runCommand("scoreboard objectives setdisplay list bpd_test");
			sp.getServer().runCommand("tp @p 0.5 300 0.5 0 -90");
			context.waitTicks(20);

			for (int latency : LATENCIES) {
				context.runOnClient(mc -> {
					PlayerInfo info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
					setLatency(info, latency);
					mc.gui.hud.getChat().clearMessages(false);
				});
				context.getInput().holdKey(options -> options.keyPlayerList);
				context.waitTicks(3);
				Path shot = context.takeScreenshot("bpd-tab-" + latency + "ms");
				context.getInput().releaseKey(options -> options.keyPlayerList);
				int expected = PingColors.getColor(latency) & 0xFFFFFF;
				int matches = countColor(shot, expected);
				System.out.println("[bpd-test] " + latency + "ms: " + matches + " pixels in #" + Integer.toHexString(expected));
				check(matches > 15, "the " + latency + "ms ping number is drawn in its auto color");
			}

			// With bars on, the mod calls the vanilla ping icon through its invoker.
			Config config = BetterPingDisplayMod.instance().getConfig();
			boolean bars = config.shouldRenderPingBars();
			context.runOnClient(mc -> config.setShouldRenderPingBars(true));
			context.getInput().holdKey(options -> options.keyPlayerList);
			context.waitTicks(3);
			Path withBars = context.takeScreenshot("bpd-tab-with-bars");
			context.getInput().releaseKey(options -> options.keyPlayerList);
			context.runOnClient(mc -> config.setShouldRenderPingBars(bars));
			check(countColor(withBars, PingColors.getColor(LATENCIES[2]) & 0xFFFFFF) > 15, "the ping number is still drawn next to the bars");

			context.setScreen(() -> new YaclConfigScreenFactory().create(null));
			context.waitTicks(5);
			context.takeScreenshot("bpd-config");
			context.setScreen(() -> null);
		}
	}

	private static void setLatency(PlayerInfo info, int latency) {
		try {
			Field field = PlayerInfo.class.getDeclaredField("latency");
			field.setAccessible(true);
			field.setInt(info, latency);
		} catch (ReflectiveOperationException e) {
			throw new RuntimeException(e);
		}
	}

	/** Counts pixels within a small tolerance of {@code rgb}; text pixels keep their exact color. */
	private static int countColor(Path screenshot, int rgb) {
		try {
			BufferedImage image = ImageIO.read(screenshot.toFile());
			int er = (rgb >> 16) & 0xFF, eg = (rgb >> 8) & 0xFF, eb = rgb & 0xFF;
			int matches = 0;
			for (int y = 0; y < image.getHeight() / 3; y++)
				for (int x = 0; x < image.getWidth(); x++) {
					int p = image.getRGB(x, y);
					int r = (p >> 16) & 0xFF, g = (p >> 8) & 0xFF, b = p & 0xFF;
					if (Math.abs(r - er) + Math.abs(g - eg) + Math.abs(b - eb) < 24)
						matches++;
				}
			return matches;
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
	}

	private static void check(boolean ok, String what) {
		if (!ok)
			throw new AssertionError("Failed: " + what);
		System.out.println("[bpd-test] ok: " + what);
	}
}
