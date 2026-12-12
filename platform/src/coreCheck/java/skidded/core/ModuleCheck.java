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

/** Contrôles de l'API de modules : plages, capacités, cycle de vie, isolation des fautes, commandes, ligne du smoke. */
final class ModuleCheck {
    static final String[] MATRIX = {"1.8.9", "1.16.1", "1.16.5", "1.20.4", "1.21.11"};

    private ModuleCheck() {
    }

    // --- modules de test

    @Supported(from = "1.8.9")
    static final class Everywhere extends Module {
        final List<String> log = new ArrayList<String>();
        Setting<Integer> level;
        int attacks;
        int packets;
        int renders;

        Everywhere() {
            super(Category.PVP, "partout");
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
            super(Category.PVP, "1.8.9 seulement");
        }
    }

    @Supported(from = "1.16.1")
    static final class Modern extends Module {
        Modern() {
            super(Category.FARM, "1.16.1 et apres");
        }
    }

    @Supported(from = "1.8.9")
    static final class NeedsContainer extends Module {
        NeedsContainer() {
            super(Category.FARM, "a besoin d'un conteneur", Capability.CONTAINER, Capability.PLAYER);
        }
    }

    @Supported(from = "1.8.9")
    static final class Faulty extends Module {
        Faulty() {
            super(Category.SPEEDRUN, "plante au tick");
        }

        @Override
        protected void tick() {
            throw new IllegalStateException("tick casse");
        }
    }

    @Supported(from = "1.8.9")
    static final class FaultyEnable extends Module {
        FaultyEnable() {
            super(Category.SPEEDRUN, "plante a l'activation");
        }

        @Override
        protected void onEnable() {
            listen(AttackEvent.class, new EventBus.Listener<AttackEvent>() {
                @Override
                public void on(AttackEvent e) {
                    throw new AssertionError("l'abonnement aurait du etre annule");
                }
            });
            throw new IllegalStateException("enable casse");
        }
    }

    @Supported(from = "1.8.9")
    static final class BadSetting extends Module {
        BadSetting() {
            super(Category.PVP, "mauvaise cle");
        }

        @Override
        protected void init() {
            setting(Setting.bool("autre.cle", true));
        }
    }

    static final class NoRange extends Module {
        NoRange() {
            super(Category.PVP, "sans plage");
        }
    }

    @Supported(from = "1.20.4", to = "1.8.9")
    static final class Inverted extends Module {
        Inverted() {
            super(Category.PVP, "plage inversee");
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
        check(McVersion.parse("1.9").compareTo(McVersion.parse("1.10")) < 0, "1.9 < 1.10 : comparaison numerique, pas du texte");
        check(McVersion.parse("1.8.9").compareTo(McVersion.parse("1.9")) < 0, "1.8.9 < 1.9");
        check(McVersion.parse("1.16").equals(McVersion.parse("1.16.0")) && McVersion.parse("1.16").hashCode() == McVersion.parse("1.16.0").hashCode(), "1.16 = 1.16.0");
        check(McVersion.parse("1.16.5").isAtLeast(McVersion.parse("1.16.5")) && McVersion.parse("1.16.5").isAtMost(McVersion.parse("1.16.5")), "bornes comprises");
        check(McVersion.parse("1.21.11").toString().equals("1.21.11"), "toString garde le texte");
        for (final String bad : new String[] {"", "1..2", "1.x", "1.16.5-pre1", ".1", "1.", "1.12345"}) {
            fails(new Runnable() {
                @Override
                public void run() {
                    McVersion.parse(bad);
                }
            }, "version invalide : " + bad);
        }
        fails(new Runnable() {
            @Override
            public void run() {
                McVersion.parse(null);
            }
        }, "version nulle");
    }

    private static void registration() {
        final ModuleManager m = manager(new FakeHost("1.16.5"));
        m.register(new Everywhere());
        fails(new Runnable() {
            @Override
            public void run() {
                m.register(new Everywhere());
            }
        }, "doublon");
        fails(new Runnable() {
            @Override
            public void run() {
                m.register(new NoRange());
            }
        }, "sans @Supported");
        fails(new Runnable() {
            @Override
            public void run() {
                m.register(new Inverted());
            }
        }, "plage inversee");
        fails(new Runnable() {
            @Override
            public void run() {
                m.register(new Module(Category.PVP, "anonyme") {
                });
            }
        }, "classe anonyme : pas de nom");
        check(m.all().size() == 1 && m.find("EVERYWHERE") != null && m.find("nope") == null, "recherche insensible a la casse");
        check(!m.find("everywhere").isEnabled() && m.config().find("everywhere.enabled") != null, "reglage enabled cree, module inactif au depart");
    }

    private static void ranges() {
        for (String v : MATRIX) {
            FakeHost host = new FakeHost(v);
            ModuleManager m = standard(host);
            check(m.enable("Everywhere") == null, v + " : Everywhere s'active");
            boolean legacy = v.equals("1.8.9");
            boolean modern = !legacy;
            String l = m.enable("Legacy");
            String n = m.enable("Modern");
            check((l == null) == legacy, v + " : Legacy actif seulement sous 1.8.9");
            check((n == null) == modern, v + " : Modern actif de 1.16.1 a 1.21.11");
            check(legacy || l.startsWith("hors plage (1.8.9..1.8.9"), v + " : raison de Legacy : " + l);
            check(modern || n.startsWith("hors plage (1.16.1.., version 1.8.9)"), v + " : raison de Modern : " + n);
            check(m.find("Legacy").isEnabled() == legacy && m.find("Modern").isEnabled() == modern, v + " : etat reel = plage");
        }
        FakeHost host = new FakeHost("1.16.5");
        host.capabilities = EnumSet.of(Capability.PLAYER, Capability.PRINT);
        ModuleManager m = standard(host);
        String why = m.enable("NeedsContainer");
        check(why != null && why.equals("capacite manquante : [CONTAINER]"), "capacite manquante : " + why);
        check(!m.find("NeedsContainer").isEnabled(), "refuse = inactif");
        check(m.enable("nope").startsWith("module inconnu"), "module inconnu");
        host.capabilities = EnumSet.allOf(Capability.class);
        check(m.enable("NeedsContainer") == null, "l'hote fournit la capacite : actif");
        check(m.seed() == null, "graine inconnue au depart");
        m.setSeed(Long.valueOf(-42L));
        check(m.seed().longValue() == -42L, "graine partagee");
    }

    private static void lifecycle() {
        FakeHost host = new FakeHost("1.16.5");
        ModuleManager m = standard(host);
        Everywhere e = (Everywhere) m.find("Everywhere");
        m.tick();
        check(e.log.isEmpty(), "inactif : ni onEnable ni tick");
        m.bus().post(new AttackEvent(1));
        check(e.attacks == 0, "inactif : pas d'abonnement");
        check(m.enable("Everywhere") == null && m.enable("Everywhere") == null, "enable deux fois : sans effet");
        m.tick();
        m.tick();
        m.render2D(null);
        m.render3D(null);
        m.bus().post(new AttackEvent(1));
        check(e.log.equals(Arrays.asList("enable", "tick", "tick")), "ordre : " + e.log);
        check(e.attacks == 1 && e.renders == 1, "evenement et rendu delivres");
        check(e.level.get() == 3 && m.config().find("everywhere.level") == e.level, "reglage declare dans la config");
        check(m.config().find("everywhere.enabled").serialize().equals("true"), "reglage enabled suit l'etat");
        m.disable("Everywhere");
        m.disable("Everywhere");
        m.tick();
        m.bus().post(new AttackEvent(2));
        check(e.log.equals(Arrays.asList("enable", "tick", "tick", "disable")) && e.attacks == 1, "desactive : onDisable une fois, abonnement annule : " + e.log);
        check(m.config().find("everywhere.enabled").serialize().equals("false"), "enabled retombe a false");
        m.enable("Everywhere");
        m.bus().post(new AttackEvent(3));
        check(e.attacks == 2, "reactive : abonnement refait, sans doublon");
        final int[] ticks = {0};
        m.scheduler().runLater(2, new Runnable() {
            @Override
            public void run() {
                ticks[0]++;
            }
        });
        m.tick();
        m.tick();
        check(ticks[0] == 1, "le gestionnaire tique son planificateur");
        final ModuleManager other = manager(new FakeHost("1.16.5"));
        fails(new Runnable() {
            @Override
            public void run() {
                other.register(new BadSetting());
            }
        }, "cle de reglage hors du nom du module");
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
        check(m.enable("Faulty") == null, "Faulty s'active");
        String why = m.enable("FaultyEnable");
        check(why != null && why.contains("IllegalStateException") && !fe.isEnabled(), "onEnable qui leve : refus " + why);
        check(m.errorCount() == 1, "une erreur comptee");
        m.bus().post(new AttackEvent(1));
        check(e.attacks == 1, "l'abonnement du module qui a echoue est annule, les autres restent");
        m.tick();
        check(!f.isEnabled() && f.lastError().contains("tick casse"), "module en faute desactive : " + f.lastError());
        check(m.errorCount() == 2 && e.log.contains("tick"), "l'autre module a bien tique malgre la faute");
        check(host.printed.size() == 1 && host.printed.get(0).contains("Faulty desactive (tick)"), "la faute est annoncee : " + host.printed);
        m.tick();
        check(m.errorCount() == 2, "desactive : plus d'erreur");
        check(m.config().find("faulty.enabled").serialize().equals("false"), "enabled retombe a false");
    }

    private static void packets() {
        FakeHost host = new FakeHost("1.16.5");
        ModuleManager m = standard(host);
        Everywhere e = (Everywhere) m.find("Everywhere");
        PacketEvent off = m.bus().post(new PacketEvent(PacketEvent.Direction.INBOUND, new ChatPacket("cancel")));
        check(e.packets == 0 && !off.isCancelled(), "inactif : le paquet passe");
        m.enable("Everywhere");
        PacketEvent a = m.bus().post(new PacketEvent(PacketEvent.Direction.INBOUND, new ChatPacket("hello")));
        PacketEvent b = m.bus().post(new PacketEvent(PacketEvent.Direction.INBOUND, new ChatPacket("cancel")));
        check(e.packets == 2 && !a.isCancelled() && b.isCancelled(), "paquets livres, annulation visible par l'emetteur");
    }

    private static void commands() {
        FakeHost host = new FakeHost("1.16.5");
        ModuleManager m = standard(host);
        check(!m.command("bonjour") && !m.command(".") && !m.command(".5") && !m.command("..") && !m.command(null) && !m.command(""), "pas une commande : envoye au serveur");
        check(m.command(".inconnue") && host.printed.get(0).startsWith("commande inconnue : .inconnue"), "commande inconnue : consommee");
        host.printed.clear();
        check(m.command(".ping"), ".ping consommee meme si le module est inactif");
        check(host.printed.get(0).startsWith("commande inconnue"), "commande de module : inexistante tant que le module est inactif");
        host.printed.clear();
        m.command(".toggle Everywhere");
        check(host.printed.get(0).equals("Everywhere : active") && m.find("Everywhere").isEnabled(), ".toggle active");
        m.command(".ping a b");
        check(host.printed.get(1).equals("pong 2"), "commande du module actif : " + host.printed);
        m.command(".t legacy");
        check(host.printed.get(2).startsWith("Legacy : refuse, hors plage"), ".toggle d'un module hors plage : " + host.printed.get(2));
        m.command(".toggle nope");
        m.command(".toggle");
        check(host.printed.get(3).equals("module inconnu : nope") && host.printed.get(4).startsWith("usage"), "erreurs de .toggle");
        host.printed.clear();
        m.command(".modules");
        check(host.printed.size() == 4 && host.printed.get(0).startsWith("[x] Everywhere (PVP, 1.8.9..)") && host.printed.get(1).startsWith("[ ] Modern")
                && host.printed.get(3).equals("1 module(s) indisponible(s) sur 1.16.5"), ".modules : " + host.printed);
        host.printed.clear();
        m.command(".set everywhere.level 7");
        m.command(".set everywhere.level 99");
        m.command(".set everywhere.level abc");
        m.command(".set nope.x 1");
        check(host.printed.get(0).equals("everywhere.level = 7") && host.printed.get(1).equals("everywhere.level = 10")
                && host.printed.get(2).startsWith("valeur invalide") && host.printed.get(3).startsWith("reglage inconnu"), ".set : " + host.printed);
        host.printed.clear();
        m.command(".help");
        check(host.printed.size() == 2 && host.printed.get(1).startsWith(".ping"), ".help liste les commandes des modules actifs : " + host.printed);
        // restauration depuis la config : la plage s'applique aussi au demarrage
        m.disable("Everywhere");
        m.config().find("everywhere.enabled").deserialize("true");
        m.config().find("legacy.enabled").deserialize("true");
        List<String> refused = m.restoreFromConfig();
        check(m.find("Everywhere").isEnabled() && !m.find("Legacy").isEnabled() && refused.size() == 1 && refused.get(0).startsWith("Legacy : hors plage"),
                "restauration : " + refused);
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
            check(!m.find("Everywhere").isEnabled() && !m.find("Faulty").isEnabled(), "le smoke rend les modules desactives");
        }
        FakeHost host = new FakeHost("1.16.5");
        ModuleManager m = standard(host);
        check(m.selfTest().finish(false).endsWith("ticked=no KO"), "sans tick : rouge");
        m = standard(host);
        m.register(new Faulty());
        ModuleManager.SelfTest t = m.selfTest();
        m.tick();
        check(t.finish(true).contains("errors=1 ticked=yes KO"), "une faute pendant le smoke : rouge");
        m = standard(host);
        m.enable("Everywhere");
        check(m.selfTest().finish(true).contains("enabled=[Everywhere,") && m.find("Everywhere").isEnabled(), "un module deja actif le reste apres le smoke");
    }
}
