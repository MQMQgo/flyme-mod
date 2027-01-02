# Executed in memory by this application, never installed as a boot script.
# The app supplies a fixed rules block with validated literal host names.
dir=/data/adb/io.github.mqmqgo.flymemod.privacy
src="$dir/hosts"
dst=/system/etc/hosts
live="/proc/1/root$dst"

global_ns() {
    init_ns=$(readlink /proc/1/ns/mnt) && [ -n "$init_ns" ] &&
        [ "$(readlink /proc/self/ns/mnt)" = "$init_ns" ]
}

private_dir() {
    [ -d "$dir" ] && [ ! -L "$dir" ] && [ "$(stat -c %u:%a "$dir")" = 0:700 ]
}

is_ours() {
    private_dir && [ -f "$src" ] && [ ! -L "$src" ] || return 1
    own_id=$(stat -c %d:%i "$src") && [ -n "$own_id" ] &&
        [ "$(stat -c %d:%i "$live")" = "$own_id" ] &&
        grep -qxF '# BEGIN mqmqgo.flyme.privacy' "$live"
}

inspect_hosts() {
    [ -r "$live" ] && [ -r /proc/1/mountinfo ] || return 1
    if is_ours; then
        if [ "$(tail -n "$lines" "$live")" = "$block" ]; then
            echo on
        else
            echo changed
        fi
        return 0
    fi
    # Never stack onto, remove, or execute the scripts of another Hosts tool.
    count=$(grep -Fc " $dst " /proc/1/mountinfo)
    case "$count" in
        0) ;;
        ''|*[!0-9]*) return 1 ;;
        *) echo occupied; return 0 ;;
    esac
    if grep -qE 'flymemod_privacy_hosts|mqmqgo\.flyme\.privacy' "$live"; then
        echo occupied
    elif [ "$?" = 1 ]; then
        echo off
    else
        return 1
    fi
}
