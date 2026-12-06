#!/bin/sh
set -eu
umask 077
root=$1
arch=$(dpkg --print-architecture)
case "$arch" in
    amd64) digest=a294bfa86aa1c660734a061301ee3fe39b3349d707cd27f7bbaf0cb3d6621ec9 ;;
    arm64) digest=e2d1d25df57ff4c705f95f479f2bbb14be6478a5d3e092bd9de475ec68d2eb80 ;;
    *) echo "Unsupported Linux architecture: $arch" >&2; exit 1 ;;
esac
target="$root/client-55173-$arch"
if [ -x "$target/opt/QQ/qq" ]; then exit 0; fi
stage=$(mktemp -d "$root/.install.XXXXXXXX")
trap 'rm -rf "$stage"' EXIT
pkg="QQ_3.2.36_261202_${arch}_01.deb"
download() {
    curl --fail --silent --show-error --location --proto '=https' --proto-redir '=https' --connect-timeout 20 --max-time 900 --retry 2 -o "$stage/client.deb" "$1"
}
# The official release endpoint may return HTTP 403; both sources use the same pinned digest.
if ! download "https://qqdl.gtimg.cn/qqfile/QQNTV2/9.9.38/release/94678ac2/$pkg"; then
    echo "QQ official download unavailable; using the checksum-pinned release mirror" >&2
    download "https://github.com/a1515333102/QQ-Releases/releases/download/9.9.38%2B3.2.36/$pkg"
fi
(cd "$stage" && echo "$digest  client.deb" | sha256sum -c -)
test "$(dpkg-deb -f "$stage/client.deb" Architecture)" = "$arch"
dpkg-deb -x "$stage/client.deb" "$stage/unpacked"
test -x "$stage/unpacked/opt/QQ/qq"
mv -T "$stage/unpacked" "$target"
