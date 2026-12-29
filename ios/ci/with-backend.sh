#!/bin/bash
# Run a command against a disposable loopback-only copy of the packaged Spring service.
set -euo pipefail
umask 077
root=$PWD
test -f ios/ci/Fixture.java
jar=$(python3 -c 'import glob; (jar,)=glob.glob("target/personal-journal-*.jar"); print(jar)')
work=$(mktemp -d "${TMPDIR:-/tmp}/jianzhang.XXXXXXXX")
pid=
cleanup() {
    if [[ -n "$pid" ]]; then kill "$pid" 2>/dev/null || true; wait "$pid" || true; fi
    python3 -c 'import shutil,sys; shutil.rmtree(sys.argv[1])' "$work"
}
trap cleanup EXIT
cd "$work"
cat >root.conf <<'EOF'
[req]
distinguished_name=dn
prompt=no
x509_extensions=ca
[dn]
CN=Jianzhang CI disposable root
[ca]
basicConstraints=critical,CA:TRUE
keyUsage=critical,keyCertSign,cRLSign
EOF
cat >leaf.conf <<'EOF'
basicConstraints=critical,CA:FALSE
keyUsage=critical,digitalSignature,keyEncipherment
extendedKeyUsage=serverAuth
subjectAltName=IP:127.0.0.1,DNS:localhost
EOF
openssl req -new -newkey rsa:2048 -nodes -keyout root.key -x509 -days 2 -sha256 -config root.conf -out root.pem 2>/dev/null
openssl req -new -newkey rsa:2048 -nodes -keyout leaf.key -subj /CN=localhost -out leaf.csr 2>/dev/null
openssl x509 -req -in leaf.csr -CA root.pem -CAkey root.key -CAcreateserial -days 1 -sha256 -extfile leaf.conf -out leaf.pem
openssl x509 -in root.pem -outform DER -out root.cer
unzip -q "$root/$jar" 'BOOT-INF/classes/*' 'BOOT-INF/lib/*'
cp "$root/ios/ci/Fixture.java" .
cp_path=BOOT-INF/classes
for lib in BOOT-INF/lib/*.jar; do cp_path="$cp_path:$lib"; done
java -m jdk.compiler/com.sun.tools.javac.Main -proc:none -cp "$cp_path" Fixture.java
env -i PATH="$PATH" HOME="$work" java -cp ".:$cp_path" Fixture >service.log 2>&1 &
pid=$!
for i in {1..90}; do
    if [[ -f ready ]]; then break; fi
    if ! kill -0 "$pid" 2>/dev/null; then break; fi
    sleep 1
done
if [[ ! -f ready ]]; then tail -60 service.log; exit 1; fi
curl --noproxy '*' --cacert root.pem -fsS https://127.0.0.1:18443/healthz
echo ' HTTPS fixture ready'
if [[ -n "${PHONE:-}" && "${GITHUB_ACTIONS:-}" == true ]]; then
    xcrun simctl keychain "$PHONE" add-root-cert root.cer
fi
cd "$root"
export JIANZHANG_TEST_CA="$work/root.pem"
"$@"
