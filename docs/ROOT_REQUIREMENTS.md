# Root requirements — which components need it

The phone is stock and unrooted. This is the honest map of what works without
root, what needs it, and what needs more than root.

Legend: **none** = works on stock; **root** = needs `su`; **kernel** = needs a
kernel change (out of scope by the brief); **unlock** = needs bootloader unlock.

---

## 1. By capability

| Capability | Root | Why | Notes for the J8 |
|---|---|---|---|
| Reading build props (`getprop`) | none | — | works |
| Reading `/proc/meminfo`, `df` | none | — | works |
| `dumpsys` for display, battery, package info | none | some sections are redacted for apps | enough for the probe |
| Listing packages (`pm list packages`) | none | — | works |
| Reading `/system` and `/vendor` file *names* | none | world-readable directories | works; contents may be denied |
| Opening `/dev/binder` from an app | root | SELinux: app domains are denied the binder device; apps reach binder only through the framework | the probe cannot test this unrooted |
| Mount namespaces, `unshare`, `pivot_root` | root | `CAP_SYS_ADMIN` | — |
| `setenforce 0` | root | — | needed by any container runtime |
| Writing to `/data/local/tmp/...` as a staging area | none (app-private) but a *system* tree there needs root for ownership/labels | SELinux labels must be set | — |
| Loop-mounting an ext4 image | root | `mount` | — |
| Starting a second `servicemanager` | root **and** a free binder context | see below | **not possible on kernel 3.18** |
| Stopping the host zygote | root | — | what OneOS does to free RAM |
| `resetprop` (restoring host props) | root + Magisk/APatch | a KernelSU/Knox-hostile prop area | — |
| Creating a second Android user (`pm create-user`) | root on Samsung | `fw.max_users` is 1 and not exposed | Secure Folder is the OEM front end for this |
| `proot` Linux distribution | none | ptrace-based path faking | works in Termux; runs Linux, not Android |
| App virtualisation (VirtualApp-style) | none | runs inside an app process | works; is not a separate framework |
| Flashing an image | unlock | bootloader | wipes the phone |

---

## 2. The one item that is not a root question

"Start a second `servicemanager`" is the only entry that root alone cannot buy.

- Root gives you the ability to `open("/dev/binder")` and to call the ioctl that
  registers a service manager.
- The kernel gives you **one** binder context. Handle 0 is already owned by One
  UI's `servicemanager`, and the driver will not hand it out twice
  [cite:467ef19c].
- Only binderfs (Linux 5.0+) or extra statically compiled binder devices change
  that, and both mean a kernel change [cite:f2ecd21f].

So: root is necessary for every container approach and **not sufficient** for
any of them on this phone.

---

## 3. What root would and would not unlock, in order of value

| If you root, you gain | Value on this device |
|---|---|
| Full `dumpsys`, `/proc` and vendor inspection | real — better diagnosis, still no guest |
| Mounting and inspecting a GSI image on the phone | real — useful for preparing a flash |
| A Linux `chroot`/`proot` environment with real mounts | moderate — a Linux desktop, not Android |
| `pm create-user` for a genuine second user | moderate — an environment, not a framework |
| A second Android framework | **nothing** — blocked by binder |
| Stopping One UI to free RAM for a guest | only useful if there is a guest |

---

## 4. Risk of rooting this specific phone

Stated plainly, because it changes the calculus:

1. **Bootloader unlock wipes the device** and, on Samsung, permanently trips Knox
   (`0x1`), which disables Secure Folder, Samsung Pay and some banking apps even
   after re-locking.
2. **No official KernelSU support.** KernelSU targets GKI 5.10+; on a 3.18
   Samsung kernel it needs a hand-ported kernel patch, i.e. a custom kernel.
3. **Magisk is the plausible route** — it still supports API 29 — but the phone
   must be unlocked first, so Knox trips regardless.
4. **Nothing in this package roots, unlocks or flashes anything.** Every step
   above is a decision for you, on your device, with a stock firmware copy in
   hand.

---

## 5. Recommendation on root

**Do not root for the container path**, because root does not unlock it.

**Root/unlock only if you choose the flashed-ROM path**, and then understand the
exchange: you get a working second Android at native speed, and you lose One UI
and Knox permanently. That is the real trade, and it is worth making only if a
modern Android on this hardware matters more to you than Secure Folder and
Samsung's payment stack.
