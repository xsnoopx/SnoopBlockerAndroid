#!/usr/bin/env python3
"""Validate the embedded Snoop Blocker domain lists.

Checks duplicates, parent-redundant entries, domain syntax, and samples that
must block / must not block. Parent entries block subdomains, matching the app.
"""
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[1]
FILES = [
    ROOT / "app/src/main/assets/snoop-dns.txt",
    ROOT / "app/src/main/assets/snoop-dns-extra.txt",
]
DOMAIN_RE = re.compile(
    r"^(?=.{1,253}$)(?!-)[a-z0-9-]{1,63}(?<!-)"
    r"(\.(?!-)[a-z0-9-]{1,63}(?<!-))+$"
)

MUST_BLOCK = """
googleads.g.doubleclick.net pagead2.googlesyndication.com adservice.google.com
ads.google.com admob.googleapis.com an.facebook.com ads-api.tiktok.com
sdk.applovin.com config.unityads.unity3d.com sdk.ironsrc.com ads.vungle.com
ads.mintegral.com ads.pangle.io live.chartboost.com adc3-launch.adcolony.com
ads.inmobi.com ads.pubmatic.com fastlane.rubiconproject.com ib.adnxs.com
aax.amazon-adsystem.com mobile.yandex.net ads.my.com cdn.ogury.io nativo.com
cd.connatix.com freestar.com ezoic.net analytics.pinterest.com
smetrics.samsung.com data.mistat.india.xiaomi.com
""".split()

MUST_NOT_BLOCK = """
www.google.com accounts.google.com play.google.com android.googleapis.com
play.googleapis.com www.googleapis.com fonts.googleapis.com www.youtube.com
i.ytimg.com www.whatsapp.com web.whatsapp.com www.instagram.com
www.facebook.com graph.facebook.com www.netflix.com www.spotify.com
store.steampowered.com github.com api.github.com www.microsoft.com
www.apple.com www.gov.br acesso.gov.br www.bcb.gov.br www.itau.com.br
www.bradesco.com.br www.bb.com.br www.caixa.gov.br www.nubank.com.br
shopee.com.br mercadolivre.com.br www.amazon.com.br g1.globo.com
""".split()


def load_values():
    values = []
    for path in FILES:
        for line in path.read_text(encoding="utf-8").splitlines():
            value = line.strip().lower()
            if value and not value.startswith("#"):
                values.append(value)
    return values


def main():
    values = load_values()
    domains = set(values)
    errors = []

    if len(values) != len(domains):
        errors.append(f"duplicates: {len(values) - len(domains)}")

    invalid = sorted(d for d in domains if not DOMAIN_RE.match(d))
    if invalid:
        errors.append(f"invalid domains: {invalid[:20]}")

    redundant = []
    for domain in domains:
        parts = domain.split(".")
        if any(".".join(parts[i:]) in domains for i in range(1, len(parts) - 1)):
            redundant.append(domain)
    if redundant:
        errors.append(f"parent-redundant entries: {sorted(redundant)[:20]}")

    def blocked(host):
        parts = host.split(".")
        return any(".".join(parts[i:]) in domains for i in range(len(parts) - 1))

    missing = [h for h in MUST_BLOCK if not blocked(h)]
    if missing:
        errors.append(f"must-block hosts not covered: {missing}")

    false_positives = [h for h in MUST_NOT_BLOCK if blocked(h)]
    if false_positives:
        errors.append(f"essential hosts blocked: {false_positives}")

    print(f"domains: {len(domains)}")
    print(f"duplicates: {len(values) - len(domains)}")
    print(f"parent-redundant: {len(redundant)}")
    print(f"invalid: {len(invalid)}")
    if errors:
        print("FAILED")
        for error in errors:
            print("-", error)
        return 1
    print("OK")
    return 0


if __name__ == "__main__":
    sys.exit(main())
