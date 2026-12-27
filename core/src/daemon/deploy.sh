# Read a case-checked, SHA-pinned artifact from the signed APK only. This script never
# downloads code, modifies a CLI config, opens a port, or overwrites an existing binary.
set -eu
PATH=/usr/bin:/bin; export PATH
umask 077
op=$1
sha=$2
case "$sha" in *[!0-9a-f]*|'') exit 42;; esac
[ "${#sha}" = 64 ] || exit 42
case "$op" in inspect|install) ;; *) exit 42;; esac
me=$(id -u)
system=$(uname -s)
metadata() {
    case "$system" in Linux) stat -c '%u %a' -- "$1";; *) exit 42;; esac
}
owned() {
    [ ! -L "$1" ] || return 1
    meta=$(metadata "$1") || return 1
    owner=${meta% *}
    mode=${meta#* }
    case "$mode" in ''|*[!0-7]*) return 1;; esac
    [ "$owner" = "$me" ] && [ $((0$mode & 022)) = 0 ]
}
case "${HOME:-}" in /*) ;; *) exit 42;; esac
[ -d "$HOME" ] && owned "$HOME" || exit 42
dir=$HOME
# Older clients scan every SHA directly under termkite/rust-v1 during retirement.
for name in .local lib termkite managed rust-v1 "$sha"; do
    dir=$dir/$name
    if [ ! -e "$dir" ] && [ ! -L "$dir" ]; then
        [ "$op" = install ] || exit 41
        mkdir "$dir" 2>/dev/null || [ -d "$dir" ] || exit 42
    fi
    [ -d "$dir" ] && owned "$dir" || exit 42
done
target=$dir/termkite-daemon
verify() {
    [ -f "$target" ] && [ -x "$target" ] && owned "$target" || return 1
    check "$target"
}
check() {
    case "$system" in
        Linux) actual=$(sha256sum < "$1") || return 1;;
        *) return 1;;
    esac
    [ "${actual%% *}" = "$sha" ]
}
if [ -e "$target" ] || [ -L "$target" ]; then verify || exit 42; exit 0; fi
[ "$op" = install ] || exit 41
tmp=$(mktemp "$dir/.incoming.XXXXXXXX") || exit 42
trap 'rm -f -- "$tmp"' EXIT
trap 'exit 1' HUP INT TERM
cat > "$tmp" && check "$tmp" && chmod 700 "$tmp" || exit 42
# Hard-link atomically without replacing a mismatched or live executable.
ln "$tmp" "$target" 2>/dev/null || [ -f "$target" ] || exit 42
verify || exit 42
