"""Skidded Launcher : comptes offline (non premium) + Fabric + Skidded Client."""
import hashlib, json, re, shutil, subprocess, threading, tkinter as tk
from pathlib import Path
from tkinter import ttk, messagebox

import minecraft_launcher_lib as mll

ROOT = Path.home() / ".skidded-launcher"
GAME = ROOT / "game"
CONF = ROOT / "config.json"
CLIENT_JAR = Path(__file__).parent / "mods" / "skidded-client.jar"  # copié depuis build/libs du client
CLIENT_MC = "26.2"  # shortcut: un seul jar pour l'instant, les autres versions viendront avec la résolution version -> jar
# Plancher testé du client : fabric-loader de gradle/libs.versions.toml, fabricloader de fabric.mod.json, docs/compat-matrix.md.
# Le loader 0.19.3 plante avec ViaFabricPlus 5.0.3 (Mixin 0.17.3, MixinExtras 0.5.4) ; 0.20.0 n'a pas été testé.
LOADER_MIN = (0, 20, 1)


def profil_loader(ids, mc):
    """Profil fabric-loader-<x.y.z>-<mc> du loader le plus récent parmi `ids` ; refuse un loader sous LOADER_MIN."""
    profils = {}
    for i in ids:
        m = re.fullmatch(rf"fabric-loader-(\d+)\.(\d+)\.(\d+)-{re.escape(mc)}", i)
        if m:
            profils[tuple(map(int, m.groups()))] = i
    if not profils:
        raise RuntimeError(f"Aucun profil Fabric Loader pour {mc}")
    v = max(profils)
    if v < LOADER_MIN:
        raise RuntimeError(f"Fabric Loader {'.'.join(map(str, v))} installé, le client exige >= {'.'.join(map(str, LOADER_MIN))}")
    return profils[v]


def uuid_offline(pseudo: str) -> str:
    # Même calcul que Java UUID.nameUUIDFromBytes("OfflinePlayer:" + pseudo) : c'est l'UUID que le serveur offline attend
    h = bytearray(hashlib.md5(f"OfflinePlayer:{pseudo}".encode()).digest())
    h[6] = (h[6] & 0x0F) | 0x30
    h[8] = (h[8] & 0x3F) | 0x80
    return h.hex()


def charger_conf() -> dict:
    try:
        return json.loads(CONF.read_text())
    except (OSError, ValueError):
        return {"pseudo": "Skidded", "version": CLIENT_MC, "ram": 4, "fabric": True, "snapshots": False}


class Launcher(tk.Tk):
    def __init__(self):
        super().__init__()
        self.title("Skidded Launcher")
        self.geometry("460x330")
        self.resizable(False, False)
        self.conf = charger_conf()
        self.versions = {}

        self.pseudo = tk.StringVar(value=self.conf["pseudo"])
        self.version = tk.StringVar(value=self.conf["version"])
        self.ram = tk.IntVar(value=self.conf["ram"])
        self.fabric = tk.BooleanVar(value=self.conf["fabric"])
        self.snap = tk.BooleanVar(value=self.conf["snapshots"])
        self.statut = tk.StringVar(value="Prêt.")

        f = ttk.Frame(self, padding=16)
        f.pack(fill="both", expand=True)
        ttk.Label(f, text="Pseudo (compte offline)").pack(anchor="w")
        ttk.Entry(f, textvariable=self.pseudo).pack(fill="x", pady=(0, 8))
        ttk.Label(f, text="Version").pack(anchor="w")
        self.combo = ttk.Combobox(f, textvariable=self.version, state="readonly")
        self.combo.pack(fill="x", pady=(0, 8))
        ttk.Checkbutton(f, text="Snapshots", variable=self.snap, command=self.remplir).pack(anchor="w")
        ttk.Checkbutton(f, text="Fabric + Skidded Client", variable=self.fabric).pack(anchor="w")
        ttk.Label(f, text="RAM (Go)").pack(anchor="w", pady=(8, 0))
        ttk.Scale(f, from_=1, to=16, variable=self.ram, command=lambda v: self.ram.set(round(float(v)))).pack(fill="x")
        ttk.Label(f, textvariable=self.ram).pack(anchor="w")
        self.barre = ttk.Progressbar(f)
        self.barre.pack(fill="x", pady=8)
        ttk.Label(f, textvariable=self.statut).pack(anchor="w")
        self.bouton = ttk.Button(f, text="JOUER", command=self.jouer)
        self.bouton.pack(fill="x", pady=8)
        self.remplir()

    def remplir(self):
        try:
            tous = mll.utils.get_version_list()
        except Exception as e:  # réseau coupé : on garde la version courante
            self.statut.set(f"Liste des versions indisponible : {e}")
            self.combo["values"] = [self.version.get()]
            return
        ok = ("release", "snapshot") if self.snap.get() else ("release",)
        self.combo["values"] = [v["id"] for v in tous if v["type"] in ok]

    def jouer(self):
        pseudo = self.pseudo.get().strip()
        if not (3 <= len(pseudo) <= 16 and pseudo.replace("_", "").isalnum()):
            return messagebox.showerror("Pseudo", "3 à 16 caractères : lettres, chiffres, _")
        self.conf = {"pseudo": pseudo, "version": self.version.get(), "ram": self.ram.get(),
                     "fabric": self.fabric.get(), "snapshots": self.snap.get()}
        ROOT.mkdir(parents=True, exist_ok=True)
        CONF.write_text(json.dumps(self.conf))
        self.bouton.config(state="disabled")
        threading.Thread(target=self.lancer, daemon=True).start()

    def maj(self, texte):
        self.after(0, self.statut.set, texte)

    def lancer(self):
        try:
            mc, c = self.conf["version"], self.conf
            cb = {"setStatus": self.maj,
                  "setMax": lambda m: self.after(0, lambda: self.barre.config(maximum=max(m, 1))),
                  "setProgress": lambda p: self.after(0, lambda: self.barre.config(value=p))}
            GAME.mkdir(parents=True, exist_ok=True)
            if c["fabric"]:
                # jamais de Fabric nu : sans jar du client pour cette version, on ne lance rien
                if mc != CLIENT_MC:
                    raise RuntimeError(f"Pas de jar du client pour {mc}, seul {CLIENT_MC} existe")
                if not CLIENT_JAR.exists():
                    raise RuntimeError(f"Jar du client absent : mods/{CLIENT_JAR.name}")
                mll.fabric.install_fabric(mc, GAME, callback=cb)
                vid = profil_loader([v["id"] for v in mll.utils.get_installed_versions(GAME)], mc)
                mods = GAME / "mods"
                mods.mkdir(exist_ok=True)
                shutil.copy2(CLIENT_JAR, mods / CLIENT_JAR.name)
            else:
                mll.install.install_minecraft_version(mc, GAME, callback=cb)
                vid = mc
            self.maj("Lancement…")
            cmd = mll.command.get_minecraft_command(vid, GAME, {
                "username": c["pseudo"], "uuid": uuid_offline(c["pseudo"]), "token": "0",
                "jvmArguments": [f"-Xmx{c['ram']}G", f"-Xms{min(2, c['ram'])}G"],
                "launcherName": "SkiddedLauncher"})
            subprocess.Popen(cmd, cwd=GAME)
            self.maj("Minecraft démarre.")
        except Exception as e:
            self.maj(f"Erreur : {e}")
        finally:
            self.after(0, lambda: self.bouton.config(state="normal"))


if __name__ == "__main__":
    u = uuid_offline("Notch")  # auto-test : UUID v3, stable
    assert len(u) == 32 and u[12] == "3" and u == uuid_offline("Notch")
    ids = ["fabric-loader-0.18.4-26.2", "fabric-loader-0.20.1-26.2", "fabric-loader-0.20.1-1.21.4", "26.2"]
    assert profil_loader(ids, "26.2") == "fabric-loader-0.20.1-26.2"  # le plus récent, pas le premier de la liste
    for trop_vieux in (["fabric-loader-0.19.4-26.2"], ["fabric-loader-0.20.1-1.21.4"]):
        try:
            profil_loader(trop_vieux, "26.2")
        except RuntimeError:
            continue
        raise AssertionError(trop_vieux)
    Launcher().mainloop()
