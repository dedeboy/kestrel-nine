from __future__ import annotations

import html as html_lib
import json
import logging
import os
import re
import socket
import ssl
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor, as_completed
from pathlib import Path
from typing import Any

from cryptography import x509
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.serialization import pkcs7

log = logging.getLogger("kestrel.webterm")

KNOWN_WEB_HOSTS: dict[str, str] = {
    "Deriv-Demo": "mt5-demo-web.deriv.com",
    "DerivSVG-Server": "mt5-real01-web.deriv.com",
    "DerivSVG-Server-02": "mt5-real02-web.deriv.com",
    "DerivSVG-Server-03": "mt5-real03-web.deriv.com",
    "ICMarketsSC-Demo": "mt5demo.icmarkets.com",
    "ICMarketsSC-MT5": "mt5web.icmarkets.com",
    "ICMarketsSC-MT5-2": "mt502web.icmarkets.com",
    "ICMarketsSC-MT5-Demo03": "mt5demo03.icmarkets.com",
    "Exness-MT5Real8": "mt5real8.exwebterm.com",
    "Exness-MT5Trial9": "mt5trial9.exwebterm.com",
}

KNOWN_PATTERNS: dict[str, dict[str, Any]] = {
    "Exness": {"host": "{code}.exwebterm.com", "port": 443},
}

_TERMINAL_PATH = "/terminal"
_DEFAULT_TIMEOUT = 6.0
_USER_AGENT = "Mozilla/5.0 (Linux; Android 14) KestrelNine/1.0"
_SKIP_DOMAINS = {
    "duckduckgo.com", "google.com", "googleusercontent.com", "gstatic.com", "youtube.com",
    "facebook.com", "instagram.com", "twitter.com", "x.com", "linkedin.com", "reddit.com",
    "wikipedia.org", "github.com", "cloudflare.com", "cloudflare-dns.com", "mozilla.org",
    "w3.org", "schema.org", "doubleclick.net", "trustpilot.com", "forexpeacearmy.com",
    "investing.com", "babypips.com", "yandex.com", "bing.com", "yahoo.com", "amazon.com",
    "apple.com", "microsoft.com", "cdnjs.com", "jsdelivr.net", "unpkg.com", "fontawesome.com",
    "googleapis.com", "googletagmanager.com", "hotjar.com", "zendesk.com", "intercom.com",
}
_CONFIG_LOCK = threading.Lock()
_DATA_DIR: Path | None = None
_BUNDLE_PATH: Path | None = None
_EXTRA_PATH: Path | None = None
_ORIGINAL_BUNDLED: Any = None
_PATCHED = False


def default_data_dir() -> Path:
    raw = os.environ.get("KESTREL_DATA_DIR")
    if raw:
        return Path(raw).expanduser().resolve()
    return (Path(__file__).resolve().parents[2] / "data").resolve()


def _patch_mt5direct() -> None:
    global _ORIGINAL_BUNDLED, _PATCHED
    if _PATCHED:
        return
    try:
        import mt5direct.discovery as discovery
    except Exception:
        return
    _ORIGINAL_BUNDLED = discovery.bundled_registry

    def _safe_bundled_registry() -> dict[str, Any]:
        data: dict[str, Any] = {"servers": {}, "patterns": {}}
        try:
            original = _ORIGINAL_BUNDLED()
            if isinstance(original, dict):
                data["servers"].update(original.get("servers") or {})
                data["patterns"].update(original.get("patterns") or {})
        except Exception:
            pass
        data["servers"].update(KNOWN_WEB_HOSTS)
        if _DATA_DIR is not None:
            data["servers"].update(_load_hosts(_DATA_DIR))
        data["patterns"].update(KNOWN_PATTERNS)
        if _DATA_DIR is not None:
            for k, v in _load_patterns(_DATA_DIR).items():
                data["patterns"].setdefault(k, v)
        return data

    discovery.bundled_registry = _safe_bundled_registry
    _PATCHED = True


def configure_discovery(data_dir: Path | str | None = None) -> Path:
    global _DATA_DIR, _BUNDLE_PATH, _EXTRA_PATH
    path = Path(data_dir).expanduser().resolve() if data_dir is not None else default_data_dir()
    with _CONFIG_LOCK:
        _DATA_DIR = path
        path.mkdir(parents=True, exist_ok=True)
        os.environ["MT5DIRECT_CACHE_DIR"] = str(path / "mt5direct")
        _BUNDLE_PATH = path / "tls_bundle.pem"
        _EXTRA_PATH = path / "webterm_ca.pem"
        _patch_mt5direct()
        _rebuild_bundle_locked()
    return path


def _data_dir() -> Path:
    if _DATA_DIR is None:
        return configure_discovery(default_data_dir())
    return _DATA_DIR


def _hosts_path(data_dir: Path) -> Path:
    return data_dir / "webterm_hosts.json"


def _patterns_path(data_dir: Path) -> Path:
    return data_dir / "webterm_patterns.json"


def _read_json(path: Path) -> dict[str, Any]:
    try:
        data = json.loads(path.read_text())
        return data if isinstance(data, dict) else {}
    except Exception:
        return {}


def _write_json(path: Path, data: dict[str, Any]) -> None:
    try:
        path.parent.mkdir(parents=True, exist_ok=True)
        tmp = path.with_suffix(path.suffix + ".tmp")
        tmp.write_text(json.dumps(data, indent=2, sort_keys=True))
        tmp.replace(path)
    except Exception:
        log.debug("could not persist %s", path, exc_info=True)


def _load_hosts(data_dir: Path) -> dict[str, str]:
    raw = _read_json(_hosts_path(data_dir)).get("servers") or {}
    if not isinstance(raw, dict):
        return {}
    return {str(k): str(v) for k, v in raw.items() if k and v}


def _load_patterns(data_dir: Path) -> dict[str, dict[str, Any]]:
    raw = _read_json(_patterns_path(data_dir)).get("patterns") or {}
    if not isinstance(raw, dict):
        return {}
    return {str(k): v for k, v in raw.items() if isinstance(v, dict)}


def known_hosts() -> dict[str, str]:
    data = _data_dir()
    hosts: dict[str, str] = {}
    hosts.update(KNOWN_WEB_HOSTS)
    try:
        from mt5direct.discovery import learned_registry
        learned = learned_registry().get("servers") or {}
        if isinstance(learned, dict):
            hosts.update({str(k): str(v) for k, v in learned.items() if k and v})
    except Exception:
        pass
    hosts.update(_load_hosts(data))
    return hosts


def remember_host(server: str, host: str, port: int = 443) -> None:
    data = _data_dir()
    address = host if not port or port == 443 else f"{host}:{port}"
    hosts = _read_json(_hosts_path(data))
    servers = hosts.get("servers") if isinstance(hosts.get("servers"), dict) else {}
    servers[str(server)] = address
    hosts["servers"] = servers
    hosts["version"] = 1
    _write_json(_hosts_path(data), hosts)
    try:
        from mt5direct.discovery import Endpoint, remember
        remember(Endpoint(host=host, port=port, server=server))
    except Exception:
        log.debug("mt5direct remember failed", exc_info=True)


def _remember_pattern(broker: str, host_template: str, port: int = 443) -> None:
    if not broker or "{code}" not in host_template:
        return
    data = _data_dir()
    doc = _read_json(_patterns_path(data))
    patterns = doc.get("patterns") if isinstance(doc.get("patterns"), dict) else {}
    patterns.setdefault(broker, {"host": host_template, "port": port})
    doc["patterns"] = patterns
    doc["version"] = 1
    _write_json(_patterns_path(data), doc)


def normalize_host(value: str) -> tuple[str, int]:
    raw = value.strip()
    if not raw:
        raise ValueError("Empty web terminal host")
    if "://" not in raw:
        raw = "https://" + raw
    parsed = urllib.parse.urlsplit(raw)
    host = (parsed.hostname or "").strip().lower().rstrip(".")
    if not host or not re.match(r"^[a-z0-9][a-z0-9.-]*\.[a-z]{2,}$", host):
        raise ValueError(f"Invalid web terminal host: {value!r}")
    port = parsed.port or 443
    if not 0 < port < 65536:
        raise ValueError("Invalid web terminal port")
    return host, port


def _base_ca_pem() -> bytes:
    chunks: list[bytes] = []
    try:
        import certifi
        p = Path(certifi.where())
        if p.is_file():
            chunks.append(p.read_bytes())
    except Exception:
        pass
    try:
        paths = ssl.get_default_verify_paths()
        candidates = [paths.cafile, paths.openssl_cafile, "/etc/ssl/certs/ca-certificates.crt", "/etc/pki/tls/certs/ca-bundle.crt"]
        for item in candidates:
            if item:
                p = Path(item)
                if p.is_file():
                    data = p.read_bytes()
                    if data not in chunks:
                        chunks.append(data)
    except Exception:
        pass
    return b"\n".join(chunks)


def _rebuild_bundle_locked() -> None:
    if _BUNDLE_PATH is None:
        return
    try:
        base = _base_ca_pem()
        extra = _EXTRA_PATH.read_bytes() if _EXTRA_PATH and _EXTRA_PATH.is_file() else b""
        bundle = base + (b"\n" if base and extra else b"") + extra
        tmp = _BUNDLE_PATH.with_suffix(".pem.tmp")
        tmp.write_bytes(bundle)
        tmp.replace(_BUNDLE_PATH)
        os.environ["SSL_CERT_FILE"] = str(_BUNDLE_PATH)
        os.environ["WEBSOCKET_CLIENT_CA_BUNDLE"] = str(_BUNDLE_PATH)
        os.environ["REQUESTS_CA_BUNDLE"] = str(_BUNDLE_PATH)
    except Exception:
        log.debug("could not rebuild TLS bundle", exc_info=True)


def _ssl_context() -> ssl.SSLContext:
    data = _data_dir()
    bundle = data / "tls_bundle.pem"
    if bundle.is_file():
        try:
            return ssl.create_default_context(cafile=str(bundle))
        except Exception:
            pass
    return ssl.create_default_context()


def _unverified_context() -> ssl.SSLContext:
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
    ctx.check_hostname = False
    ctx.verify_mode = ssl.CERT_NONE
    return ctx


def _read_bytes(url: str, timeout: float, context: ssl.SSLContext) -> bytes:
    req = urllib.request.Request(url, headers={"User-Agent": _USER_AGENT, "Accept": "*/*"})
    with urllib.request.urlopen(req, timeout=max(0.5, timeout), context=context) as resp:
        return resp.read(2_000_000)


def _parse_certs(data: bytes) -> list[x509.Certificate]:
    certs: list[x509.Certificate] = []
    try:
        certs.extend(x509.load_pem_x509_certificates(data))
        if certs:
            return certs
    except Exception:
        pass
    try:
        certs.append(x509.load_der_x509_certificate(data))
        return certs
    except Exception:
        pass
    try:
        certs.extend(pkcs7.load_der_pkcs7_certificates(data))
        return certs
    except Exception:
        pass
    try:
        certs.extend(pkcs7.load_pem_pkcs7_certificates(data))
    except Exception:
        pass
    return certs


def _fetch_issuer_certs(url: str, timeout: float) -> list[x509.Certificate]:
    parsed = urllib.parse.urlsplit(url)
    if parsed.scheme not in ("http", "https"):
        return []
    try:
        data = _read_bytes(url, timeout, _unverified_context())
    except Exception:
        return []
    return _parse_certs(data)


def _capture_missing_chain(host: str, port: int, timeout: float = 5.0) -> bool:
    data_dir = _data_dir()
    extra_path = data_dir / "webterm_ca.pem"
    der: bytes | None = None
    try:
        with socket.create_connection((host, port), timeout=timeout) as raw:
            with _unverified_context().wrap_socket(raw, server_hostname=host) as tls:
                der = tls.getpeercert(binary_form=True)
    except Exception:
        return False
    if not der:
        return False
    seen: set[bytes] = set()
    added: list[bytes] = []
    current_der = der
    for _ in range(6):
        seen.add(current_der)
        try:
            cert = x509.load_der_x509_certificate(current_der)
        except Exception:
            break
        try:
            ext = cert.extensions.get_extension_for_oid(x509.ExtensionOid.AUTHORITY_INFORMATION_ACCESS).value
        except Exception:
            break
        issuer_url = None
        for desc in ext:
            if desc.access_method == x509.oid.AuthorityInformationAccessOID.CA_ISSUERS:
                loc = desc.access_location
                if isinstance(loc, x509.UniformResourceIdentifier):
                    issuer_url = loc.value
                    break
        if not issuer_url:
            break
        certs = _fetch_issuer_certs(issuer_url, timeout)
        if not certs:
            break
        progressed = False
        next_der = None
        for issuer in certs:
            try:
                issuer_der = issuer.public_bytes(serialization.Encoding.DER)
            except Exception:
                continue
            if issuer_der in seen:
                continue
            seen.add(issuer_der)
            try:
                added.append(issuer.public_bytes(serialization.Encoding.PEM))
            except Exception:
                continue
            if next_der is None:
                next_der = issuer_der
            progressed = True
            try:
                if issuer.subject == issuer.issuer:
                    next_der = None
            except Exception:
                pass
        if not progressed or next_der is None:
            break
        current_der = next_der
    if not added:
        return False
    try:
        existing = extra_path.read_text() if extra_path.is_file() else ""
        pieces = [existing] if existing else []
        for pem in added:
            text = pem.decode("ascii", "ignore")
            if text in existing:
                continue
            pieces.append(text)
        extra_path.write_text("\n".join(pieces) + "\n")
    except Exception:
        log.debug("could not write extra CA certificates", exc_info=True)
        return False
    global _BUNDLE_PATH, _EXTRA_PATH
    with _CONFIG_LOCK:
        _BUNDLE_PATH = data_dir / "tls_bundle.pem"
        _EXTRA_PATH = extra_path
        _rebuild_bundle_locked()
    return True


def _is_ssl_error(exc: BaseException) -> bool:
    seen = set()
    cur: BaseException | None = exc
    while cur is not None and id(cur) not in seen:
        seen.add(id(cur))
        if isinstance(cur, ssl.SSLError):
            return True
        cur = cur.__cause__ or cur.__context__
    if isinstance(exc, urllib.error.URLError) and isinstance(exc.reason, ssl.SSLError):
        return True
    text = str(exc).lower()
    return "certificate verify failed" in text or "unable to get local issuer" in text


def fetch_text(url: str, timeout: float = _DEFAULT_TIMEOUT) -> str:
    _data_dir()
    context = _ssl_context()
    try:
        return _read_bytes(url, timeout, context).decode("utf-8", "replace")
    except Exception as exc:
        if not _is_ssl_error(exc):
            raise
        parsed = urllib.parse.urlsplit(url)
        host = parsed.hostname or ""
        port = parsed.port or (443 if parsed.scheme == "https" else 80)
        if host and _capture_missing_chain(host, port, min(timeout, 5.0)):
            return _read_bytes(url, timeout, _ssl_context()).decode("utf-8", "replace")
        raise


def probe_terminal(host: str, port: int = 443, timeout: float = 4.0) -> list[dict[str, Any]]:
    address = host if port == 443 else f"{host}:{port}"
    url = f"https://{address}{_TERMINAL_PATH}"
    try:
        page = fetch_text(url, timeout=timeout)
    except Exception:
        return []
    try:
        from mt5direct.discovery import parse_terminal_params
        params = parse_terminal_params(page)
    except Exception:
        params = None
    if not isinstance(params, dict):
        return []
    servers = []
    for item in params.get("servers") or []:
        if isinstance(item, dict) and item.get("server"):
            servers.append({
                "server": str(item.get("server")),
                "broker": str((params.get("broker") or {}).get("name", "")),
                "build": int(params.get("build") or 0),
            })
    return servers


def _ddg_search(query: str, timeout: float = 6.0) -> tuple[list[str], str]:
    url = "https://html.duckduckgo.com/html/?q=" + urllib.parse.quote_plus(query)
    try:
        page = fetch_text(url, timeout=timeout)
    except Exception:
        return [], ""
    links: list[str] = []
    for match in re.finditer(r'<a[^>]+class="[^"]*result__a[^"]*"[^>]*href="([^"]+)"[^>]*>(.*?)</a>', page, re.S | re.I):
        href = html_lib.unescape(match.group(1))
        if href.startswith("//"):
            href = "https:" + href
        try:
            parsed = urllib.parse.urlsplit(href)
            if "duckduckgo.com" in (parsed.hostname or ""):
                qs = urllib.parse.parse_qs(parsed.query)
                if qs.get("uddg"):
                    href = urllib.parse.unquote(qs["uddg"][0])
            if href.startswith("http"):
                links.append(href)
        except Exception:
            continue
    text = html_lib.unescape(re.sub(r"<[^>]+>", " ", page))
    snippets = " ".join(re.findall(r'class="[^"]*result__snippet[^"]*"[^>]*>(.*?)</(?:a|div)>', page, re.S | re.I))
    snippets = html_lib.unescape(re.sub(r"<[^>]+>", " ", snippets))
    return list(dict.fromkeys(links))[:8], (text[:200_000] + "\n" + snippets)


_DOMAIN = r"[A-Za-z0-9][A-Za-z0-9.-]*\.[A-Za-z]{2,}(?::\d{2,5})?"


def _extract_pair_hosts(text: str, server: str) -> list[str]:
    hosts: list[str] = []
    target = server.lower()
    for match in re.finditer(r"\[\s*['\"]([^'\"]+)['\"]\s*,\s*['\"](" + _DOMAIN + r")['\"]\s*\]", text):
        first, second = match.group(1), match.group(2)
        if first.lower() == target:
            hosts.append(second)
        elif second.lower() == target:
            hosts.append(first)
    for match in re.finditer(r"\[\s*['\"](" + _DOMAIN + r")['\"]\s*,\s*['\"]([^'\"]+)['\"]\s*\]", text):
        first, second = match.group(1), match.group(2)
        if second.lower() == target:
            hosts.append(first)
        elif first.lower() == target:
            hosts.append(second)
    for pattern, server_group, host_group in (
        (r"""['"]?server['"]?\s*[:=]\s*['"]([^'"]+)['"][^\n}]{0,240}?['"]?host['"]?\s*[:=]\s*['"](""" + _DOMAIN + r""")['"]""", 1, 2),
        (r"""['"]?host['"]?\s*[:=]\s*['"](""" + _DOMAIN + r""")['"][^\n}]{0,240}?['"]?server['"]?\s*[:=]\s*['"]([^'"]+)['"]""", 2, 1),
    ):
        for m in re.finditer(pattern, text, re.I):
            if m.group(server_group).lower() == target:
                hosts.append(m.group(host_group))
    return list(dict.fromkeys(hosts))


def _extract_domains(text: str, server: str, provider_name: str) -> list[str]:
    found: list[str] = []
    broker_token = re.sub(r"[^a-z0-9]", "", (provider_name or server.split("-")[0]).lower())
    for raw in re.findall(r"https?://([A-Za-z0-9][A-Za-z0-9.-]*)", text, re.I):
        host = raw.strip(".").lower()
        if not host or host in _SKIP_DOMAINS:
            continue
        if any(host == d or host.endswith("." + d) for d in _SKIP_DOMAINS):
            continue
        if (broker_token and broker_token in host.replace("-", "")) or any(k in host for k in ("webterm", "terminal", "webtrader", "mt5", "trade")):
            found.append(host)
    return list(dict.fromkeys(found))


def _domain_guesses(server: str, provider_name: str) -> list[str]:
    broker, _, code = server.partition("-")
    guesses: list[str] = []
    broker_clean = re.sub(r"[^a-z0-9]", "", (provider_name or broker).lower())
    code_clean = re.sub(r"[^a-z0-9]", "", code.lower())
    broker_lower = broker.lower()
    if code_clean and broker_lower:
        guesses.extend([
            f"{code_clean}.{broker_lower}webterm.com",
            f"{code_clean}.webterminal-{broker_lower}.com",
        ])
    if code_clean and broker_clean:
        guesses.extend([
            f"mt5{code_clean}.{broker_clean}.com",
            f"{code_clean}.{broker_clean}.com",
            f"webtrader.{broker_clean}.com",
            f"mt5.{broker_clean}.com",
        ])
    return list(dict.fromkeys(guesses))


def _registry_hosts(server: str, provider_name: str) -> list[str]:
    hosts: list[str] = []
    known = known_hosts()
    if server in known:
        hosts.append(known[server])
    try:
        from mt5direct.discovery import candidate_addresses, load_registry
        reg = load_registry(remote=False)
        hosts.extend(candidate_addresses(server, reg))
    except Exception:
        pass
    hosts.extend(_domain_guesses(server, provider_name))
    cleanup: list[str] = []
    for address in hosts:
        try:
            host, port = normalize_host(address)
            cleanup.append(host if port == 443 else f"{host}:{port}")
        except Exception:
            continue
    return list(dict.fromkeys(cleanup))


def _split_host_port(address: str) -> tuple[str, int]:
    host, _, port = address.partition(":")
    return host, int(port) if port else 443


def _match_server(servers: list[dict[str, Any]], server: str) -> bool:
    target = server.lower()
    return any(str(item.get("server", "")).lower() == target for item in servers)


def resolve_web_host(
    server: str,
    *,
    provider_name: str = "",
    host: str | None = None,
    timeout: float = 20.0,
    search: bool = True,
) -> str:
    configure_discovery(_data_dir())
    server = server.strip()
    if not server:
        raise ValueError("A trade server name is required")
    if host:
        host_clean, port = normalize_host(host)
        address = host_clean if port == 443 else f"{host_clean}:{port}"
        try:
            servers = probe_terminal(host_clean, port, timeout=min(8.0, timeout))
            if _match_server(servers, server):
                remember_host(server, host_clean, port)
        except Exception:
            pass
        return address
    known = known_hosts()
    if server in known:
        address = known[server]
        try:
            host_clean, port = _split_host_port(address)
            remember_host(server, host_clean, port)
        except Exception:
            pass
        return address
    deadline = time.monotonic() + max(3.0, timeout)
    candidates: list[str] = []
    seen_candidates: set[str] = set()

    def add_candidate(address_or_host: str) -> None:
        try:
            host_clean, port = normalize_host(address_or_host)
        except Exception:
            return
        key = host_clean if port == 443 else f"{host_clean}:{port}"
        if key not in seen_candidates:
            seen_candidates.add(key)
            candidates.append(key)

    for item in _registry_hosts(server, provider_name):
        add_candidate(item)

    pairs_fallback: list[str] = []

    def probe_phase() -> tuple[str, int] | None:
        if not candidates:
            return None
        with ThreadPoolExecutor(max_workers=min(10, len(candidates))) as pool:
            futures = {}
            for item in list(candidates):
                host_clean, port = _split_host_port(item)
                futures[pool.submit(probe_terminal, host_clean, port, 4.0)] = (host_clean, port)
            for fut in as_completed(futures, timeout=max(1.0, min(8.0, deadline - time.monotonic()))):
                try:
                    servers = fut.result()
                except Exception:
                    continue
                if _match_server(servers, server):
                    host_clean, port = futures[fut]
                    remember_host(server, host_clean, port)
                    return host_clean, port
        return None

    def discovery_phase() -> tuple[str, int] | None:
        if time.monotonic() >= deadline:
            return None
        broker_label = (provider_name or server.split("-")[0]).strip()
        queries = [
            f'"{server}" MT5 web terminal',
            f"{broker_label} MT5 web terminal server {server}",
            f"{broker_label} mt5 web trader terminal",
        ]
        links_by_query: list[tuple[str, list[str], str]] = []
        with ThreadPoolExecutor(max_workers=3) as pool:
            futs = {pool.submit(_ddg_search, q, 5.5): q for q in queries}
            for fut in as_completed(futs, timeout=7.0):
                try:
                    links, text = fut.result()
                except Exception:
                    continue
                q = futs[fut]
                links_by_query.append((q, links, text))
        result_links: list[str] = []
        all_text: list[str] = []
        for _q, links, text in links_by_query:
            result_links.extend(links)
            all_text.append(text)
        combined_text = "\n".join(all_text)
        for h in _extract_pair_hosts(combined_text, server):
            pairs_fallback.append(h)
            add_candidate(h)
        for d in _extract_domains(combined_text, server, provider_name):
            add_candidate(d)

        broker_token = re.sub(r"[^a-z0-9]", "", (provider_name or server.split("-")[0]).lower())
        page_links: list[str] = []
        for link in list(dict.fromkeys(result_links))[:10]:
            host = (urllib.parse.urlsplit(link).hostname or "").lower()
            if host and host not in _SKIP_DOMAINS and not any(host.endswith("." + d) for d in _SKIP_DOMAINS):
                path = urllib.parse.urlsplit(link).path.lower()
                if (broker_token and broker_token in host.replace("-", "")) or any(k in host + path for k in ("webterm", "terminal", "webtrader", "mt5", "trader")):
                    page_links.append(link)
        pages_text: list[str] = []
        if page_links and time.monotonic() < deadline:
            with ThreadPoolExecutor(max_workers=min(5, len(page_links))) as pool:
                futs = [pool.submit(fetch_text, link, 5.0) for link in page_links[:6]]
                for fut in as_completed(futs, timeout=max(1.0, min(8.0, deadline - time.monotonic()))):
                    try:
                        pages_text.append(fut.result()[:400_000])
                    except Exception:
                        continue
        for text in pages_text:
            for h in _extract_pair_hosts(text, server):
                pairs_fallback.append(h)
                add_candidate(h)
            for m in re.finditer(r"https?://([A-Za-z0-9][A-Za-z0-9.-]*\.[A-Za-z]{2,})(/[^\s\"'<>]*)", text, re.I):
                host = m.group(1).lower()
                path = m.group(2).lower()
                if host in _SKIP_DOMAINS or any(host.endswith("." + d) for d in _SKIP_DOMAINS):
                    continue
                if any(k in host + path for k in ("webterm", "terminal", "webtrader", "mt5", "trader")):
                    add_candidate(host)
            for d in _extract_domains(text, server, provider_name):
                add_candidate(d)
        found = probe_phase()
        if found:
            return found
        for h in pairs_fallback:
            try:
                host_clean, port = _split_host_port(h)
            except Exception:
                continue
            remember_host(server, host_clean, port)
            return host_clean, port
        return None

    found = probe_phase()
    if found is None and search:
        found = discovery_phase()
    if found is None:
        raise LookupError(
            f"No MT5 Web Terminal host found for server '{server}'. "
            "Check the exact server name shown in MT5, or enter the broker's web terminal host manually."
        )
    host_clean, port = found
    return host_clean if port == 443 else f"{host_clean}:{port}"
