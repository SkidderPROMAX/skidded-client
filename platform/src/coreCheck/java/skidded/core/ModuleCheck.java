package skidded.core;

import static skidded.core.CoreCheck.check;
import static skidded.core.CoreCheck.fails;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import skidded.core.config.Config;
import skidded.core.config.Setting;
import skidded.core.event.EventBus;
import skidded.core.module.AttackEvent;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.McVersion;
import skidded.core.module.Module;
import skidded.core.module.ModuleManager;
import skidded.core.module.Supported;
import skidded.core.net.ChatPacket;
import skidded.core.net.PacketEvent;
import skidded.core.render.Renderer2D;

/** Checks of the module API: ranges, capabilities, lifecycle, fault isolation, commands, smoke line. */
final class ModuleCheck {
    static final String[] MATRIX = {"1.8.9", "1.16.1", "1.16.5", "1.20.4", "1.21.11"};

    private ModuleCheck() {
    }

    // --- test modules

    @Supported(from = "1.8.9")
    static final class Everywhere extends Module {
        final List<String> log = new ArrayList<String>();
        Setting<Integer> level;
        int attacks;
        int packets;
        int renders;

        Everywhere() {
            super(Category.PVP, "everywhere");
        }

        @Override
        protected void init() {
            level = setting(Setting.integer("everywhere.level", 3, 0, 10));
            command("ping", "", new skidded.core.module.CommandHandler() {
                @Override
                public void run(String[] args) {
                    print("pong " + args.length);
                }
            });
        }

        @Override
        protected void onEnable() {
            log.add("enable");
            listen(AttackEvent.class, new EventBus.Listener<AttackEvent>() {
                @Override
                public void on(AttackEvent e) {
                    attacks++;
                }
            });
        }

        @Override
        protected void onDisable() {
            log.add("disable");
        }

        @Override
        protected void tick() {
            log.add("tick");
        }

        @Override
        protected void packet(PacketEvent e) {
            packets++;
            if (e.packet() instanceof ChatPacket && ((ChatPacket) e.packet()).text.equals("cancel")) e.cancel();
        }

        @Override
        protected void render2D(Renderer2D r) {
            renders++;
        }
    }

    @Supported(from = "1.8.9", to = "1.8.9")
    static final class Legacy extends Module {
        Legacy() {
            super(Category.PVP, "1.8.9 only");
        }
    }

    @Supported(from = "1.16.1")
    static final class Modern extends Module {
        Modern() {
            super(Category.FARM, "1.16.1 and later");
        }
    }

    @Supported(from = "1.8.9")
    static final class NeedsContainer extends Module {
        NeedsContainer() {
            super(Category.FARM, "needs a container", Capability.CONTAINER, Capability.PLAYER);
        }
    }

    @Supported(from = "1.8.9")
    static final class Faulty extends Module {
        Faulty() {
            super(Category.SPEEDRUN, "crashes on tick");
        }

        @Override
        protected void tick() {
            throw new IllegalStateException("tick broken");
        }
    }

    @Supported(from = "1.8.9")
    static final class FaultyListener extends Module {
        FaultyListener() {
            super(Category.PVP, "crashes on attack");
        }

        @Override
        protected void onEnable() {
            listen(AttackEvent.class, new EventBus.Listener<AttackEvent>() {
                @Override
                public void on(AttackEvent e) {
                    throw new NoClassDefFoundError("missing/Thing");
                }
            });
        }
    }

    @Supported(from = "1.8.9")
    static final class FaultyEnable extends Module {
        FaultyEnable() {
            super(Category.SPEEDRUN, "crashes on enable");
        }

        @Override
        protected void onEnable() {
            listen(AttackEvent.class, new EventBus.Listener<AttackEvent>() {
                @Override
                public void on(AttackEvent e) {
                    throw new AssertionError("the subscription should have been cancelled");
                }
            });
            throw new IllegalStateException("enable broken");
        }
    }

    @Supported(from = "1.8.9")
    static final class BadSetting extends Module {
        BadSetting() {
            super(Category.PVP, "bad key");
        }

        @Override
        protected void init() {
            setting(Setting.bool("autre.cle", true));
        }
    }

    static final class NoRange extends Module {
        NoRange() {
            super(Category.PVP, "no range");
        }
    }

    @Supported(from = "1.20.4", to = "1.8.9")
    static final class Inverted extends Module {
        Inverted() {
            super(Category.PVP, "inverted range");
        }
    }

    static ModuleManager manager(FakeHost host) {
        return new ModuleManager(host, new EventBus(), new Config(), new Random(1));
    }

    static ModuleManager standard(FakeHost host) {
        ModuleManager m = manager(host);
        m.register(new Everywhere());
        m.register(new Legacy());
        m.register(new Modern());
        m.register(new NeedsContainer());
        return m;
    }

    static void run() {
        versions();
        registration();
        ranges();
        lifecycle();
        faults();
        packets();
        commands();
        selfTest();
    }

    private static void versions() {
        McVersion[] ordered = new McVersion[MATRIX.length];
        for (int i = 0; i < MATRIX.length; i++) ordered[i] = McVersion.parse(MATRIX[i]);
        for (int i = 0; i + 1 < ordered.length; i++) check(ordered[i].compareTo(ordered[i + 1]) < 0, MATRIX[i] + " < " + MATRIX[i + 1]);
        check(McVersion.parse("1.9").compareTo(McVersion.parse("1.10")) < 0, "1.9 < 1.10: numeric comparison, not text");
        check(McVersion.parse("1.8.9").compareTo(McVersion.parse("1.9")) < 0, "1.8.9 < 1.9");
        check(McVersion.parse("1.16").equals(McVersion.parse("1.16.0")) && McVersion.parse("1.16").hashCode() == McVersion.parse("1.16.0").hashCode(), "1.16 = 1.16.0");
        check(McVersion.parse("1.16.5").isAtLeast(McVersion.parse("1.16.5")) && McVersion.parse("1.16.5").isAtMost(McVersion.parse("1.16.5")), "bounds inclusive");
        check(McVersion.parse("1.21.11").toString().equals("1.21.11"), "toString keeps the text");
        for (final String bad : new String[] {"", "1..2", "1.x", "1.16.5-pre1", ".1", "1.", "1.12345"}) {
            fails(new Runnable() {
                @Override
                public void run() {
                    McVersion.parse(bad);
                }
            }, "invalid version: " + bad);
        }
        fails(new Runnable() {
            @Override
            public void run() {
                McVersion.parse(null);
            }
        }, "null version");
    }

    private static void registration() {
        final ModuleManager m = manager(new FakeHost("1.16.5"));
        m.register(new Everywhere());
        fails(new Runnable() {
            @Override
            public void run() {
                m.register(new Everywhere());
            }
        }, "duplicate");
        fails(new Runnable() {
            @Override
            public void run() {
                m.register(new NoRange());
            }
        }, "without @Supported");
        fails(new Runnable() {
            @Override
            public void run() {
                m.register(new Inverted());
            }
        }, "inverted range");
        fails(new Runnable() {
            @Override
            public void run() {
                m.register(new Module(Category.PVP, "anonymous") {
                });
            }
        }, "anonymous class: no name");
        check(m.all().size() == 1 && m.find("EVERYWHERE") != null && m.find("nope") == null, "case-insensitive lookup");
        check(!m.find("everywhere").isEnabled() && m.config().find("everywhere.enabled") != null, "enabled setting created, module inactive at the start");
    }

    private static void ranges() {
        for (String v : MATRIX) {
            FakeHost host = new FakeHost(v);
            ModuleManager m = standard(host);
            check(m.enable("Everywhere") == null, v + ": Everywhere enables");
            boolean legacy = v.equals("1.8.9");
            boolean modern = !legacy;
            String l = m.enable("Legacy");
            String n = m.enable("Modern");
            check((l == null) == legacy, v + ": Legacy active on 1.8.9 only");
            check((n == null) == modern, v + ": Modern active from 1.16.1 to 1.21.11");
            check(legacy || l.startsWith("out of range (1.8.9..1.8.9"), v + ": reason for Legacy: " + l);
            check(modern || n.startsWith("out of range (1.16.1.., version 1.8.9)"), v + ": reason for Modern: " + n);
            check(m.find("Legacy").isEnabled() == legacy && m.find("Modern").isEnabled() == modern, v + ": actual state = range");
        }
        FakeHost host = new FakeHost("1.16.5");
        host.capabilities = EnumSet.of(Capability.PLAYER, Capability.PRINT);
        ModuleManager m = standard(host);
        String why = m.enable("NeedsContainer");
        check(why != null && why.equals("missing capability: [CONTAINER]"), "missing capability: " + why);
        check(!m.find("NeedsContainer").isEnabled(), "refused = inactive");
        check(m.enable("nope").startsWith("unknown module"), "unknown module");
        host.capabilities = EnumSet.allOf(Capability.class);
        check(m.enable("NeedsContainer") == null, "the host provides the capability: active");
        check(m.seed() == null, "seed unknown at the start");
        m.setSeed(Long.valueOf(-42L));
        check(m.seed().longValue() == -42L, "shared seed");
    }

    private static void lifecycle() {
        FakeHost host = new FakeHost("1.16.5");
        ModuleManager m = standard(host);
        Everywhere e = (Everywhere) m.find("Everywhere");
        m.tick();
        check(e.log.isEmpty(), "inactive: neither onEnable nor tick");
        m.bus().post(new AttackEvent(1));
        check(e.attacks == 0, "inactive: no subscription");
        check(m.enable("Everywhere") == null && m.enable("Everywhere") == null, "enable twice: no effect");
        m.tick();
        m.tick();
        m.render2D(null);
        m.render3D(null);
        m.bus().post(new AttackEvent(1));
        check(e.log.equals(Arrays.asList("enable", "tick", "tick")), "order: " + e.log);
        check(e.attacks == 1 && e.renders == 1, "event and render delivered");
        check(e.level.get() == 3 && m.config().find("everywhere.level") == e.level, "setting declared in the config");
        check(m.config().find("everywhere.enabled").serialize().equals("true"), "enabled setting follows the state");
        m.disable("Everywhere");
        m.disable("Everywhere");
        m.tick();
        m.bus().post(new AttackEvent(2));
        check(e.log.equals(Arrays.asList("enable", "tick", "tick", "disable")) && e.attacks == 1, "disabled: onDisable once, subscription cancelled: " + e.log);
        check(m.config().find("everywhere.enabled").serialize().equals("false"), "enabled falls back to false");
        m.enable("Everywhere");
        m.bus().post(new AttackEvent(3));
        check(e.attacks == 2, "re-enabled: subscription redone, without duplicate");
        final int[] ticks = {0};
        m.scheduler().runLater(2, new Runnable() {
            @Override
            public void run() {
                ticks[0]++;
            }
        });
        m.tick();
        m.tick();
        check(ticks[0] == 1, "the manager ticks its scheduler");
        final ModuleManager other = manager(new FakeHost("1.16.5"));
        fails(new Runnable() {
            @Override
            public void run() {
                other.register(new BadSetting());
            }
        }, "setting key outside the module name");
    }

    private static void faults() {
        FakeHost host = new FakeHost("1.16.5");
        ModuleManager m = standard(host);
        Faulty f = new Faulty();
        m.register(f);
        FaultyEnable fe = new FaultyEnable();
        m.register(fe);
        Everywhere e = (Everywhere) m.find("Everywhere");
        m.enable("Everywhere");
        check(m.enable("Faulty") == null, "Faulty enables");
        String why = m.enable("FaultyEnable");
        check(why != null && why.contains("IllegalStateException") && !fe.isEnabled(), "onEnable that throws: refusal " + why);
        check(m.errorCount() == 1, "one error counted");
        m.bus().post(new AttackEvent(1));
        check(e.attacks == 1, "the failed module's subscription is cancelled, the others stay");
        m.tick();
        check(!f.isEnabled() && f.lastError().contains("tick broken"), "faulty module disabled: " + f.lastError());
        check(m.errorCount() == 2 && e.log.contains("tick"), "the other module did tick despite the fault");
        check(host.printed.size() == 1 && host.printed.get(0).contains("Faulty disabled (tick)"), "the fault is announced: " + host.printed);
        FaultyListener fl = new FaultyListener();
        m.register(fl);
        m.enable("FaultyListener");
        m.bus().post(new AttackEvent(2));
        check(!fl.isEnabled() && fl.lastError().contains("NoClassDefFoundError") && e.attacks == 2,
                "a listener that throws (even a LinkageError) disables its module only: " + fl.lastError());
        m.bus().post(new AttackEvent(3));
        check(e.attacks == 3 && m.errorCount() == 3, "and is not called again");
        host.printed.clear();
        m.tick();
        check(m.errorCount() == 3, "disabled: no more errors");
        check(m.config().find("faulty.enabled").serialize().equals("false"), "enabled falls back to false");
    }

    private static void packets() {
        FakeHost host = new FakeHost("1.16.5");
        ModuleManager m = standard(host);
        Everywhere e = (Everywhere) m.find("Everywhere");
        PacketEvent off = m.bus().post(new PacketEvent(PacketEvent.Direction.INBOUND, new ChatPacket("cancel")));
        check(e.packets == 0 && !off.isCancelled(), "inactive: the packet goes through");
        m.enable("Everywhere");
        PacketEvent a = m.bus().post(new PacketEvent(PacketEvent.Direction.INBOUND, new ChatPacket("hello")));
        PacketEvent b = m.bus().post(new PacketEvent(PacketEvent.Direction.INBOUND, new ChatPacket("cancel")));
        check(e.packets == 2 && !a.isCancelled() && b.isCancelled(), "packets delivered, cancellation visible to the sender");
    }

    private static void commands() {
        FakeHost host = new FakeHost("1.16.5");
        ModuleManager m = standard(host);
        check(!m.command("bonjour") && !m.command(".") && !m.command(".5") && !m.command("..") && !m.command(null) && !m.command(""), "not a command: sent to the server");
        check(m.command(".inconnue") && host.printed.get(0).startsWith("unknown command: .inconnue"), "unknown command: consumed");
        host.printed.clear();
        check(m.command(".ping"), ".ping consumed even if the module is inactive");
        check(host.printed.get(0).startsWith("unknown command"), "module command: nonexistent while the module is inactive");
        host.printed.clear();
        m.command(".toggle Everywhere");
        check(host.printed.get(0).equals("Everywhere: enabled") && m.find("Everywhere").isEnabled(), ".toggle enables");
        m.command(".ping a b");
        check(host.printed.get(1).equals("pong 2"), "active module's command: " + host.printed);
        m.command(".t legacy");
        check(host.printed.get(2).startsWith("Legacy: refused, out of range"), ".toggle of an out-of-range module: " + host.printed.get(2));
        m.command(".toggle nope");
        m.command(".toggle");
        check(host.printed.get(3).equals("unknown module: nope") && host.printed.get(4).startsWith("usage"), ".toggle errors");
        host.printed.clear();
        m.command(".modules");
        check(host.printed.size() == 4 && host.printed.get(0).startsWith("[x] Everywhere (PVP, 1.8.9..)") && host.printed.get(1).startsWith("[ ] Modern")
                && host.printed.get(3).equals("1 module(s) unavailable on 1.16.5"), ".modules : " + host.printed);
        host.printed.clear();
        m.command(".set everywhere.level 7");
        m.command(".set everywhere.level 99");
        m.command(".set everywhere.level abc");
        m.command(".set nope.x 1");
        check(host.printed.get(0).equals("everywhere.level = 7") && host.printed.get(1).equals("everywhere.level = 10")
                && host.printed.get(2).startsWith("invalid value") && host.printed.get(3).startsWith("unknown setting"), ".set : " + host.printed);
        m.command(".set everywhere.enabled false");
        check(!m.find("Everywhere").isEnabled() && "false".equals(m.config().find("everywhere.enabled").serialize()), ".set x.enabled false really disables");
        m.command(".set everywhere.enabled true");
        check(m.find("Everywhere").isEnabled() && "true".equals(m.config().find("everywhere.enabled").serialize()), ".set x.enabled true really enables");
        host.printed.clear();
        m.command(".help");
        check(host.printed.size() == 2 && host.printed.get(1).startsWith(".ping"), ".help lists the active modules' commands: " + host.printed);
        // restoring from the config: the range also applies at startup
        m.disable("Everywhere");
        m.config().find("everywhere.enabled").deserialize("true");
        m.config().find("legacy.enabled").deserialize("true");
        List<String> refused = m.restoreFromConfig();
        check(m.find("Everywhere").isEnabled() && !m.find("Legacy").isEnabled() && refused.size() == 1 && refused.get(0).startsWith("Legacy: out of range"),
                "restore: " + refused);
    }

    private static void selfTest() {
        for (String v : MATRIX) {
            FakeHost host = new FakeHost(v);
            ModuleManager m = standard(host);
            m.register(new Faulty());
            m.disable("Faulty");
            ModuleManager.SelfTest t = m.selfTest();
            String line = t.finish(true);
            boolean legacy = v.equals("1.8.9");
            String enabled = legacy ? "enabled=[Everywhere, Faulty, Legacy, NeedsContainer]" : "enabled=[Everywhere, Faulty, Modern, NeedsContainer]";
            String refused = legacy ? "refused=[Modern:range]" : "refused=[Legacy:range]";
            check(line.startsWith("modules version=" + v + " caps=[ATTACK, BLOCKS,") && line.contains(enabled) && line.contains(refused)
                    && line.endsWith("errors=0 ticked=yes ok"), v + " : " + line);
            check(!m.find("Everywhere").isEnabled() && !m.find("Faulty").isEnabled(), "the smoke leaves the modules disabled");
        }
        FakeHost host = new FakeHost("1.16.5");
        ModuleManager m = standard(host);
        check(m.selfTest().finish(false).endsWith("ticked=no KO"), "without tick: red");
        m = standard(host);
        m.register(new Faulty());
        ModuleManager.SelfTest t = m.selfTest();
        m.tick();
        check(t.finish(true).contains("errors=1 ticked=yes KO"), "a fault during the smoke: red");
        m = standard(host);
        m.enable("Everywhere");
        check(m.selfTest().finish(true).contains("enabled=[Everywhere,") && m.find("Everywhere").isEnabled(), "an already active module stays so after the smoke");
    }
}
