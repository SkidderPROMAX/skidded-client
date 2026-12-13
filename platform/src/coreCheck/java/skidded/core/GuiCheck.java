package skidded.core;

import static skidded.core.CoreCheck.check;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import skidded.core.config.Config;
import skidded.core.event.EventBus;
import skidded.core.gui.ClickGui;
import skidded.core.module.Module;
import skidded.core.module.ModuleManager;
import skidded.core.module.Modules;
import skidded.core.module.misc.ModuleList;

/** Click GUI checks: toggling, settings, keys and key modes, search, text settings, profiles, and the module list HUD. */
final class GuiCheck {
    private GuiCheck() {
    }

    static void run() throws IOException {
        FakeHost host = new FakeHost("1.21.11");
        ModuleManager m = new ModuleManager(host, new EventBus(), new Config(), new Random(1));
        for (Module x : Modules.create()) m.register(x);
        final int[] saves = {0};
        ClickGui gui = new ClickGui(m, () -> saves[0]++);
        RecordingRenderer r = new RecordingRenderer();
        gui.render(r, 0, 0);
        check(r.drew("Combat") && r.drew("Misc") && r.drew("KIDDED") && r.drew("ModuleList"), "sidebar and panels drawn: " + r.texts);
        check(gui.area("module:Reach") != null && gui.area("module:ModuleList") != null, "the modules of the visible panels are clickable");
        check(gui.area("module:AutoFarm") == null, "a panel that does not fit the screen starts hidden");

        Module list = m.find("ModuleList");
        click(gui, r, "module:ModuleList", 0);
        check(list.isEnabled() && saves[0] == 1, "left click enables and saves");
        click(gui, r, "module:ModuleList", 0);
        check(!list.isEnabled() && saves[0] == 2, "second left click disables");
        click(gui, r, "module:ModuleList", 1);
        check(gui.isExpanded(list) && gui.area("setting:modulelist.background") != null && gui.area("bind:ModuleList") != null,
                "right click opens the settings and the key row");
        check(gui.area("setting:modulelist.enabled") == null && gui.area("setting:modulelist.bind") == null, "on/off and key are not listed as settings");
        click(gui, r, "setting:modulelist.background", 0);
        check("false".equals(m.config().find("modulelist.background").serialize()), "a switch flips");
        click(gui, r, "setting:modulelist.side", 0);
        check("LEFT".equals(m.config().find("modulelist.side").serialize()), "a choice moves to the next value");
        click(gui, r, "setting:modulelist.side", 1);
        check("RIGHT".equals(m.config().find("modulelist.side").serialize()), "right click: previous value, wrapping");

        // key: click the row, press a key; the mode row then appears
        click(gui, r, "bind:ModuleList", 0);
        check(gui.keyPressed("K"), "a key that cannot be bound is swallowed while waiting");
        check(gui.keyPressed("F7") && "F7".equals(m.effectiveKey(list)), "F7 bound: " + m.effectiveKey(list));
        gui.render(r, 0, 0);
        check(gui.area("mode:ModuleList") != null, "the mode row appears once a key is bound");
        click(gui, r, "mode:ModuleList", 0);
        check(m.holdMode(list), "mode switched to hold");
        host.keysDown.add("F7");
        m.tick();
        check(list.isEnabled(), "hold: on while the key is down");
        m.tick();
        check(list.isEnabled(), "hold: stays on while held");
        host.keysDown.remove("F7");
        m.tick();
        check(!list.isEnabled(), "hold: off on release");
        click(gui, r, "bind:ModuleList", 0);
        check(gui.keyPressed("ESCAPE") && m.effectiveKey(list) == null && !m.holdMode(list), "Escape while waiting removes the key and is not a close");
        check(!gui.keyPressed("ESCAPE"), "Escape with nothing going on closes the screen");

        // slider: a click at the left end sets the minimum
        click(gui, r, "dots:AutoClicker", 0);
        click(gui, r, "setting:autoclicker.cps", 0);
        check("1".equals(m.config().find("autoclicker.cps").serialize()), "slider click at the left end: minimum, got " + m.config().find("autoclicker.cps").serialize());

        // search
        for (char c : "reach".toCharArray()) gui.charTyped(c);
        gui.render(r, 0, 0);
        check(gui.area("module:Reach") != null && gui.area("module:AutoClicker") == null, "search keeps the matching modules only");
        check(gui.keyPressed("ESCAPE"), "Escape first clears the search");
        gui.render(r, 0, 0);
        check(gui.area("module:AutoClicker") != null, "search cleared");

        // a hidden panel shown from the sidebar, then a text setting typed
        click(gui, r, "category:FARM", 0);
        check(gui.area("module:ChestOrganizer") != null, "the sidebar shows a hidden panel");
        click(gui, r, "module:ChestOrganizer", 1);
        click(gui, r, "text:chestorganizer.titles", 0);
        gui.charTyped(',');
        gui.charTyped('x');
        check(gui.keyPressed("ENTER") && "chest,barrel,shulker,x".equals(m.config().find("chestorganizer.titles").serialize()), "a text setting is typed and committed");

        // profiles: saved, changed, loaded back
        Path dir = Files.createTempDirectory("skidded-gui-check");
        ModuleManager pm = new ModuleManager(new FakeHost("1.20.4"), new EventBus(), new Config(), new Random(1), dir);
        for (Module x : Modules.create()) pm.register(x);
        pm.enable("ModuleList");
        pm.setUserBind(pm.find("Reach"), "F4", true);
        check(pm.saveProfile("pvp").contains("saved") && pm.profiles().contains("pvp"), "profile saved: " + pm.profiles());
        pm.disable("ModuleList");
        pm.setUserBind(pm.find("Reach"), "", false);
        String loaded = pm.loadProfile("PvP");
        check(loaded.contains("loaded") && pm.find("ModuleList").isEnabled() && "F4".equals(pm.effectiveKey(pm.find("Reach"))) && pm.holdMode(pm.find("Reach")),
                "profile loaded back: modules and keys (" + loaded + ")");
        check(pm.loadProfile("nope").startsWith("unknown profile") && pm.saveProfile("../x").startsWith("profile not saved"), "unknown or unsafe profile names");
        check(pm.deleteProfile("pvp").contains("deleted") && pm.profiles().isEmpty(), "profile deleted");
        try (java.util.stream.Stream<Path> walk = Files.walk(dir)) {   // the modules may have written their own files there
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
        }

        // module list HUD: longest name first, itself and cosmetics never listed
        m.enable("AutoClicker");
        m.enable("Reach");
        m.enable("ModuleList");
        RecordingRenderer hud = new RecordingRenderer();
        java.util.List<String> lines = ModuleList.lines(m.all(), hud);
        check(lines.indexOf("AutoClicker") == 0 && lines.contains("Reach") && !lines.contains("ModuleList"), "module list order: " + lines);
        m.render2D(hud);
        check(hud.drew("AutoClicker") && hud.drew("kidded"), "module list and watermark drawn: " + hud.texts);
        check(m.command(".bind reach f6 hold") && "F6".equals(m.effectiveKey(m.find("Reach"))) && m.holdMode(m.find("Reach")), ".bind command");
        check(m.command(".bind reach none") && m.effectiveKey(m.find("Reach")) == null, ".bind none");
    }

    private static void click(ClickGui gui, RecordingRenderer r, String id, int button) {
        gui.render(r, 0, 0);
        ClickGui.Hit h = gui.area(id);
        check(h != null, "clickable: " + id);
        gui.mouseClicked(h.x + 1, h.y + 1, button);
        gui.mouseReleased(h.x + 1, h.y + 1, button);
        gui.render(r, 0, 0);
    }
}
