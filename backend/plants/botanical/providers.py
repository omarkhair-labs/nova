"""Bounded public botanical provider calls made only by ingestion jobs."""
import json
import time
from datetime import UTC, datetime
from email.utils import parsedate_to_datetime
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode, urlparse
from urllib.request import HTTPRedirectHandler, Request, build_opener

API_HOSTS = {"api.gbif.org", "api.inaturalist.org", "commons.wikimedia.org", "www.wikidata.org"}
IMAGE_HOSTS = {"static.inaturalist.org", "inaturalist-open-data.s3.amazonaws.com",
               "inaturalist-open-data.s3.us-east-1.amazonaws.com", "upload.wikimedia.org"}


class ProviderUnavailable(Exception):
    """Record a retryable job result and pause the bounded batch."""


def allowed_https(url, hosts):
    parsed = urlparse(url)
    return parsed.scheme == "https" and parsed.hostname in hosts and parsed.port in (None, 443) and not parsed.username


class ProviderRedirects(HTTPRedirectHandler):
    def redirect_request(self, request, fp, code, message, headers, url):
        hosts = API_HOSTS if urlparse(request.full_url).hostname in API_HOSTS else IMAGE_HOSTS
        if not allowed_https(url, hosts):
            raise ValueError("Provider redirected to an unsupported host.")
        return super().redirect_request(request, fp, code, message, headers, url)


class ProviderClient:
    def __init__(self):
        self.opener = build_opener(ProviderRedirects())
        self.last_request = {}
        self.blocked_until = {}
        self.requests = 0
        self.bytes = 0

    def fetch(self, url, *, maximum, hosts):
        if not allowed_https(url, hosts):
            raise ValueError("Unsupported provider URL.")
        host = urlparse(url).hostname
        if self.blocked_until.get(host, 0) > time.monotonic():
            raise ProviderUnavailable("Provider asked for a later retry.")
        time.sleep(max(0, self.last_request.get(host, 0) + 1.05 - time.monotonic()))
        self.last_request[host] = time.monotonic()
        self.requests += 1
        request = Request(url, headers={"User-Agent": "PlantupiaBotanical/1.0 (https://github.com/omarkhair-labs/nova)"})
        try:
            with self.opener.open(request, timeout=22) as response:
                data = response.read(maximum + 1)
        except HTTPError as error:
            if error.code in (429, 503):
                retry = error.headers.get("Retry-After", "60")
                try:
                    delay = int(retry) if retry.isdigit() else (
                        parsedate_to_datetime(retry) - datetime.now(UTC)
                    ).total_seconds()
                except (ValueError, TypeError):
                    delay = 60
                self.blocked_until[host] = time.monotonic() + max(60, delay)
                raise ProviderUnavailable(f"Provider returned HTTP {error.code}. Retry after {retry}.") from error
            if error.code >= 500:
                raise ProviderUnavailable(f"Provider returned HTTP {error.code}.") from error
            raise ValueError(f"Provider returned HTTP {error.code}.") from error
        except (URLError, TimeoutError) as error:
            raise ProviderUnavailable("Provider request did not complete.") from error
        self.bytes += len(data)
        if len(data) > maximum:
            raise ValueError("Provider response exceeded the byte limit.")
        return data

    def json(self, endpoint, **params):
        url = endpoint + "?" + urlencode(params)
        return json.loads(self.fetch(url, maximum=4_000_000, hosts=API_HOSTS))

    def image(self, url):
        return self.fetch(url, maximum=10_000_000, hosts=IMAGE_HOSTS)
