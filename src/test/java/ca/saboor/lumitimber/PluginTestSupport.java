package ca.saboor.lumitimber;

import org.bukkit.Server;
import org.bukkit.plugin.PluginManager;
import org.bukkit.scheduler.BukkitScheduler;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;

import static org.mockito.Mockito.*;

final class PluginTestSupport {
    private PluginTestSupport() {}

    static LumiTimberPlugin enable(Path dir, String config) throws IOException {
        Files.writeString(dir.resolve("config.yml"), config);
        var plugin = mock(LumiTimberPlugin.class, CALLS_REAL_METHODS);
        var server = mock(Server.class);
        when(server.getPluginManager()).thenReturn(mock(PluginManager.class));
        when(server.getScheduler()).thenReturn(mock(BukkitScheduler.class));
        doReturn(server).when(plugin).getServer();
        doReturn(mock(Logger.class)).when(plugin).getLogger();
        doReturn("lumitimber").when(plugin).namespace();
        doReturn(dir.toFile()).when(plugin).getDataFolder();
        doReturn(null).when(plugin).getResource("config.yml");
        doReturn(null).when(plugin).getCommand("timber");
        doNothing().when(plugin).saveDefaultConfig();
        plugin.onEnable();
        return plugin;
    }
}
