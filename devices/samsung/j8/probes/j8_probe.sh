#!/system/bin/sh
# j8_probe.sh — read-only OneOS compatibility probe for Galaxy J8 (SM-J810G).
#
# Runs UNROOTED. Every command only reads: getprop, cat on /proc and /sys,
# ls, df, uname, id, pm list. Nothing is written except this script's own
# stdout, so it is safe on a stock, locked, unrooted phone.
#
# Usage:
#   adb shell sh j8_probe.sh > j8-probe.txt
#   or on the phone:  sh j8_probe.sh > /sdcard/j8-probe.txt
#
# Output is line-oriented "key: value" so it can be diffed between runs.

set -u

say() { printf '%s\n' "$*"; }
kv() { printf '%-34s %s\n' "$1:" "$2"; }

# --- guard -------------------------------------------------------------------
if ! command -v getprop >/dev/null 2>&1; then
    say "j8_probe: getprop not found - this is not an Android host."
    say "j8_probe: run it on the phone, or through adb shell."
    exit 4
fi

prop() {
    # $1 = property name; prints "(unset)" when empty
    v=$(getprop "$1" 2>/dev/null)
    [ -n "$v" ] || v="(unset)"
    printf '%s' "$v"
}

exists() { [ -e "$1" ] && printf 'yes' || printf 'no'; }

say "=============================================================="
say " OneOS compatibility probe - Galaxy J8 (SM-J810G)"
say " read-only, unrooted"
say "=============================================================="
say ""

say "--- 1. identity ---"
kv ro.product.model "$(prop ro.product.model)"
kv ro.product.device "$(prop ro.product.device)"
kv ro.product.name "$(prop ro.product.name)"
kv ro.product.brand "$(prop ro.product.brand)"
kv ro.product.manufacturer "$(prop ro.product.manufacturer)"
kv ro.build.fingerprint "$(prop ro.build.fingerprint)"
kv ro.build.id "$(prop ro.build.id)"
kv ro.build.display.id "$(prop ro.build.display.id)"
kv ro.build.version.release "$(prop ro.build.version.release)"
kv ro.build.version.sdk "$(prop ro.build.version.sdk)"
kv ro.build.version.security_patch "$(prop ro.build.version.security_patch)"
kv ro.build.version.oneui "$(prop ro.build.version.oneui)"
kv ro.build.type "$(prop ro.build.type)"
kv ro.product.first_api_level "$(prop ro.product.first_api_level)"
say ""

say "--- 2. SoC and ABI ---"
kv ro.board.platform "$(prop ro.board.platform)"
kv ro.soc.manufacturer "$(prop ro.soc.manufacturer)"
kv ro.soc.model "$(prop ro.soc.model)"
kv ro.hardware "$(prop ro.hardware)"
kv ro.product.cpu.abi "$(prop ro.product.cpu.abi)"
kv ro.product.cpu.abilist "$(prop ro.product.cpu.abilist)"
kv ro.product.cpu.abilist64 "$(prop ro.product.cpu.abilist64)"
kv ro.product.cpu.abilist32 "$(prop ro.product.cpu.abilist32)"
kv uname.machine "$(uname -m 2>/dev/null || echo '(uname failed)')"
kv uname.release "$(uname -r 2>/dev/null || echo '(uname failed)')"
kv cpu.cores "$(grep -c '^processor' /proc/cpuinfo 2>/dev/null || echo '?')"
say ""

say "--- 3. the bitness question ---"
abilist64=$(getprop ro.product.cpu.abilist64 2>/dev/null)
if [ -n "$abilist64" ]; then
    say "  RESULT: 64-bit userspace present ($abilist64)"
else
    say "  RESULT: 32-bit-only userspace (abilist64 is empty)"
    say "  NOTE:   a 64-bit kernel with a 32-bit userspace is normal here."
    say "  NOTE:   OneOS requires a 64-bit userspace; this is a hard block."
fi
kv system.lib64 "$(exists /system/lib64)"
kv system.lib "$(exists /system/lib)"
kv app_process64 "$(exists /system/bin/app_process64)"
kv app_process32 "$(exists /system/bin/app_process32)"
kv dex2oat64 "$(exists /system/bin/dex2oat64)"
say ""

say "--- 4. Treble / VNDK / vendor ---"
kv ro.treble.enabled "$(prop ro.treble.enabled)"
kv ro.vndk.version "$(prop ro.vndk.version)"
kv ro.vendor.api_level "$(prop ro.vendor.api_level)"
kv ro.board.api_level "$(prop ro.board.api_level)"
kv ro.vendor.build.version.sdk "$(prop ro.vendor.build.version.sdk)"
kv vendor.vintf.dir "$(exists /vendor/etc/vintf)"
kv vendor.lib64 "$(exists /vendor/lib64)"
kv vendor.lib "$(exists /vendor/lib)"
say ""

say "--- 5. kernel and namespaces ---"
kv proc.version "$(cat /proc/version 2>/dev/null || echo '(unreadable)')"
kv dev.binder "$(exists /dev/binder)"
kv dev.hwbinder "$(exists /dev/hwbinder)"
kv dev.vndbinder "$(exists /dev/vndbinder)"
kv dev.binderfs "$(exists /dev/binderfs)"
kv binder.device_nodes "$(ls /dev 2>/dev/null | grep -c '^binder')"
kv binder.nodes_list "$(ls /dev 2>/dev/null | grep '^binder' | tr '\n' ' ')"
kv dev.kvm "$(exists /dev/kvm)"
kv sys.fs.bpf "$(exists /sys/fs/bpf)"
kv proc.self.ns.mnt "$(exists /proc/self/ns/mnt)"
kv proc.config.gz "$(exists /proc/config.gz)"
say ""
say "--- 5b. binder context (decides whether a guest framework can start) ---"
bnodes=$(ls /dev 2>/dev/null | grep -c '^binder')
if [ -e /dev/binderfs/binder-control ]; then
    say "  binderfs CONTROL device present: a private binder context is possible."
elif [ "${bnodes:-0}" -gt 3 ]; then
    say "  more than the three default binder nodes: a spare context may exist."
elif [ "${bnodes:-0}" -eq 0 ]; then
    say "  no binder device nodes visible (normal for an unrooted app's /dev view)."
    say "  Re-run as root to count them; the default is one context."
else
    say "  only the default binder nodes, no binderfs: ONE binder context."
    say "  A second servicemanager cannot register here, so no Android guest"
    say "  framework can start beside One UI. See docs/J8_RUNTIME_ARCHITECTURE.md."
fi
say ""

say "--- 6. SELinux ---"
kv getenforce "$(getenforce 2>/dev/null || echo '(unavailable)')"
kv selinux.context.system "$(ls -Zd /system 2>/dev/null | awk '{print $1}')"
kv selinux.context.data "$(ls -Zd /data 2>/dev/null | awk '{print $1}')"
say ""

say "--- 7. memory and storage ---"
memtotal=$(awk '/^MemTotal:/ {print $2}' /proc/meminfo 2>/dev/null)
memavail=$(awk '/^MemAvailable:/ {print $2}' /proc/meminfo 2>/dev/null)
kv mem.total_kb "${memtotal:-?}"
kv mem.available_kb "${memavail:-?}"
kv mem.total_gb "$(awk -v k="${memtotal:-0}" 'BEGIN { if (k > 0) printf "%.1f", k/1048576; else print "?" }')"
data_avail=$(df -k /data 2>/dev/null | awk 'NR==2 {print $4}')
kv data.available_kb "${data_avail:-?}"
kv data.available_gb "$(awk -v k="${data_avail:-0}" 'BEGIN { if (k > 0) printf "%.1f", k/1048576; else print "?" }')"
kv data.oneos_gate_11GiB "$(awk -v k="${data_avail:-0}" 'BEGIN { if (k*1024 >= 11811160064) print "pass"; else print "fail" }')"
say ""

say "--- 8. root ---"
kv id "$(id 2>/dev/null || echo '(no id)')"
if command -v su >/dev/null 2>&1; then
    kv su.binary "$(command -v su)"
else
    kv su.binary "(none on PATH)"
fi
kv magisk.db "$(exists /data/adb/magisk)"
kv kernelsu.db "$(exists /data/adb/ksu)"
kv apatch.db "$(exists /data/adb/ap)"
kv busybox.ksu "$(exists /data/adb/ksu/bin/busybox)"
kv busybox.magisk "$(exists /data/adb/magisk/busybox)"
say ""

say "--- 9. Samsung / One UI services ---"
kv qti.display.composer "$(service list 2>/dev/null | grep -c 'vendor.qti.hardware.display.composer')"
kv installd "$(service list 2>/dev/null | grep -c 'installd')"
kv servicemanager.entries "$(service list 2>/dev/null | wc -l)"
say ""

say "--- 10. verdict (this phone only, against OneOS gates) ---"
verdict_block=0
mark() { if [ "$2" = pass ]; then printf '  %-40s PASS  %s\n' "$1" "$3"; else printf '  %-40s BLOCK %s\n' "$1" "$3"; verdict_block=$((verdict_block + 1)); fi; }

sdk=$(getprop ro.build.version.sdk 2>/dev/null)
case "$sdk" in
    36|37) mark "host SDK is 36 or 37" pass "$sdk" ;;
    *)     mark "host SDK is 36 or 37" block "$sdk" ;;
esac

if [ -n "$abilist64" ]; then
    mark "64-bit userspace" pass "$abilist64"
else
    mark "64-bit userspace" block "abilist64 empty"
fi

mark "/system/lib64 exists" "$( [ -d /system/lib64 ] && echo pass || echo block )" "$(exists /system/lib64)"

case "$sdk" in
    3[0-9]) mark "OneOS app minSdk 31 installs" "$( [ "${sdk:-0}" -ge 31 ] && echo pass || echo block )" "host API $sdk" ;;
    *)      mark "OneOS app minSdk 31 installs" block "host API ${sdk:-?}" ;;
esac

mark "kernel pivot_root + mnt ns" "$( [ -e /proc/self/ns/mnt ] && echo pass || echo block )" "see section 5"

say ""
if [ "$verdict_block" -eq 0 ]; then
    say "  RESULT: no blocking gate found by this probe."
    say "  This does NOT mean OneOS runs; the guest image and root are still required."
else
    say "  RESULT: $verdict_block blocking gate(s) found. OneOS cannot run on this phone"
    say "  with its current architecture."
fi
say ""
say "--- end of probe ---"
