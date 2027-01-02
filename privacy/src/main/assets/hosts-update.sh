attach_hosts() {
    global_ns && [ "$(inspect_hosts)" = off ] || return 1
    if [ ! -e "$dir" ]; then mkdir -m 700 "$dir" || return 1; fi
    private_dir && [ ! -L "$src" ] || return 1
    if [ -e "$src" ]; then
        [ -f "$src" ] && grep -qxF '# BEGIN mqmqgo.flyme.privacy' "$src" || return 1
    fi
    [ -f "$dst" ] && [ ! -L "$dst" ] && [ "$(stat -c %s "$dst")" -le 1048576 ] || return 1
    tmp=$(mktemp "$dir/.hosts.XXXXXX") || return 1
    trap 'rm -f "$tmp"' EXIT
    cat "$dst" > "$tmp" && printf '\n%s\n' "$block" >> "$tmp" || return 1
    chown 0:0 "$tmp" && chmod 0644 "$tmp" || return 1
    if [ "$(getenforce)" != Disabled ]; then
        chcon u:object_r:system_file:s0 "$tmp" || return 1
    fi
    [ "$(inspect_hosts)" = off ] && mv -f "$tmp" "$src" || return 1
    mount --bind "$src" "$dst" || return 1
    [ "$(inspect_hosts)" = on ] && return 0
    if is_ours; then umount "$dst"; fi
    return 1
}

detach_hosts() {
    global_ns && is_ours && umount "$dst" || return 1
    if is_ours; then return 1; fi
    rm -f "$src" && rmdir "$dir"
}
