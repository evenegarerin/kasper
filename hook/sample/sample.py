import argparse
import datetime
import hashlib
import json
import os
import random
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

SEARCH_URL = "https://api.github.com/search/repositories"
PER_PAGE = 100
REACHABLE_RESULTS = 1000
FIRST_CREATION = datetime.datetime(2007, 10, 1, tzinfo=datetime.timezone.utc)
ONE_SECOND = datetime.timedelta(seconds=1)
MAX_ATTEMPTS_PER_REPO = 25


def say(message):
    print(f"sample: {message}", file=sys.stderr, flush=True)


def iso(moment):
    return moment.strftime("%Y-%m-%dT%H:%M:%SZ")


class Search:
    def __init__(self, cache_dir, token, min_stars, pushed_since):
        self.cache_dir = cache_dir
        self.token = token
        self.min_stars = min_stars
        self.pushed_since = pushed_since
        self.requests = 0
        self.cache_hits = 0
        os.makedirs(cache_dir, exist_ok=True)

    def query(self, created_from, created_to):
        return f"stars:>={self.min_stars} pushed:>={self.pushed_since} archived:false created:{iso(created_from)}..{iso(created_to)}"

    def page(self, created_from, created_to, page_number):
        parameters = {"q": self.query(created_from, created_to), "sort": "stars", "order": "desc", "per_page": PER_PAGE, "page": page_number}
        url = SEARCH_URL + "?" + urllib.parse.urlencode(parameters)
        cache_file = os.path.join(self.cache_dir, hashlib.sha256(url.encode()).hexdigest() + ".json")
        if os.path.exists(cache_file):
            self.cache_hits += 1
            with open(cache_file, encoding="utf-8") as handle:
                return json.load(handle)
        document = self.get(url)
        result = {
            "query": parameters["q"],
            "page": page_number,
            "total": document["total_count"],
            "incomplete": document.get("incomplete_results", False),
            "items": [compact(item) for item in document.get("items", [])],
        }
        if not result["incomplete"]:
            temporary = cache_file + ".tmp"
            with open(temporary, "w", encoding="utf-8") as handle:
                json.dump(result, handle)
            os.replace(temporary, cache_file)
        return result

    def count(self, created_from, created_to):
        return self.page(created_from, created_to, 1)["total"]

    def get(self, url):
        headers = {"Accept": "application/vnd.github+json", "X-GitHub-Api-Version": "2022-11-28", "User-Agent": "kasper-hook-sample"}
        if self.token:
            headers["Authorization"] = f"Bearer {self.token}"
        for attempt in range(8):
            self.requests += 1
            request = urllib.request.Request(url, headers=headers)
            try:
                with urllib.request.urlopen(request, timeout=60) as response:
                    body = response.read()
                    self.respect_limit(response.headers)
                    return json.loads(body)
            except urllib.error.HTTPError as error:
                if error.code in (403, 429):
                    self.wait_for_limit(error.headers, attempt)
                    continue
                if error.code >= 500:
                    time.sleep(5 * (attempt + 1))
                    continue
                raise SystemExit(f"sample: GitHub search failed with HTTP {error.code}: {error.read()[:300].decode(errors='replace')}")
            except (urllib.error.URLError, TimeoutError) as error:
                say(f"network error ({error}), retrying")
                time.sleep(5 * (attempt + 1))
        raise SystemExit("sample: GitHub search kept failing, giving up")

    def respect_limit(self, headers):
        if headers.get("X-RateLimit-Remaining") == "0":
            self.sleep_until(headers.get("X-RateLimit-Reset"))

    def wait_for_limit(self, headers, attempt):
        retry_after = headers.get("Retry-After")
        if retry_after and retry_after.isdigit():
            say(f"rate limited, waiting {int(retry_after) + 1}s")
            time.sleep(int(retry_after) + 1)
        elif headers.get("X-RateLimit-Remaining") == "0":
            self.sleep_until(headers.get("X-RateLimit-Reset"))
        else:
            delay = 60 * (attempt + 1)
            say(f"secondary rate limit, waiting {delay}s")
            time.sleep(delay)

    def sleep_until(self, reset):
        if not reset or not reset.isdigit():
            time.sleep(60)
            return
        delay = max(1, int(reset) - int(time.time()) + 1)
        say(f"search rate limit reached, waiting {delay}s")
        time.sleep(delay)


def compact(item):
    return {
        "full_name": item["full_name"],
        "clone_url": item["clone_url"],
        "html_url": item["html_url"],
        "default_branch": item.get("default_branch") or "",
        "size_kb": item.get("size") or 0,
        "stars": item.get("stargazers_count") or 0,
        "language": item.get("language") or "",
        "created_at": item.get("created_at") or "",
        "pushed_at": item.get("pushed_at") or "",
        "fork": bool(item.get("fork")),
        "archived": bool(item.get("archived")),
    }


def repository_at(search, index, created_from, created_to):
    total = search.count(created_from, created_to)
    while total > REACHABLE_RESULTS and created_to - created_from > ONE_SECOND:
        middle = created_from + (created_to - created_from) / 2
        middle = middle.replace(microsecond=0)
        left_total = search.count(created_from, middle)
        if index < left_total:
            created_to, total = middle, left_total
        else:
            index -= left_total
            created_from = middle + ONE_SECOND
            total = search.count(created_from, created_to)
    if index >= min(total, REACHABLE_RESULTS):
        return None
    items = search.page(created_from, created_to, index // PER_PAGE + 1)["items"]
    position = index % PER_PAGE
    return items[position] if position < len(items) else None


def draw(search, count, seed, max_size_kb, snapshot_end):
    population = search.count(FIRST_CREATION, snapshot_end)
    say(f"population: {population} repositories ({search.query(FIRST_CREATION, snapshot_end)})")
    if population == 0:
        raise SystemExit("sample: the search matched no repositories")
    generator = random.Random(seed)
    seen = set()
    chosen = []
    skipped = []
    attempts = 0
    while len(chosen) < count and len(seen) < population:
        attempts += 1
        if attempts > MAX_ATTEMPTS_PER_REPO * count:
            say(f"stopping after {attempts - 1} draws with {len(chosen)} repositories")
            break
        repository = repository_at(search, generator.randrange(population), FIRST_CREATION, snapshot_end)
        if repository is None or repository["full_name"] in seen:
            continue
        seen.add(repository["full_name"])
        if repository["fork"] or repository["archived"]:
            skipped.append(("excluded", repository))
        elif repository["size_kb"] > max_size_kb:
            skipped.append(("too-large", repository))
            say(f"skipping {repository['full_name']}: {repository['size_kb'] // 1024} MB is over the size cap")
        else:
            chosen.append(repository)
            say(f"{len(chosen)}/{count}: {repository['full_name']} ({repository['language'] or 'no language'}, {repository['stars']} stars)")
    return population, chosen, skipped


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--count", type=int, required=True)
    parser.add_argument("--seed", type=int, required=True)
    parser.add_argument("--snapshot", required=True)
    parser.add_argument("--min-stars", type=int, default=500)
    parser.add_argument("--max-size-mb", type=int, default=2048)
    parser.add_argument("--cache", required=True)
    parser.add_argument("--meta", required=True)
    arguments = parser.parse_args()
    snapshot = datetime.datetime.strptime(arguments.snapshot, "%Y-%m-%d").replace(tzinfo=datetime.timezone.utc)
    snapshot_end = snapshot + datetime.timedelta(days=1) - ONE_SECOND
    pushed_since = (snapshot - datetime.timedelta(days=365)).strftime("%Y-%m-%d")
    token = os.environ.get("GITHUB_TOKEN", "").strip()
    search = Search(os.path.join(arguments.cache, arguments.snapshot), token, arguments.min_stars, pushed_since)
    population, chosen, skipped = draw(search, arguments.count, arguments.seed, arguments.max_size_mb * 1024, snapshot_end)
    columns = ["full_name", "clone_url", "default_branch", "size_kb", "stars", "language", "created_at", "pushed_at", "html_url"]
    for status, repository in [("sample", r) for r in chosen] + skipped:
        print("\t".join([status] + [str(repository[column]).replace("\t", " ") for column in columns]))
    with open(arguments.meta, "w", encoding="utf-8") as handle:
        json.dump(
            {
                "population": population,
                "query": search.query(FIRST_CREATION, snapshot_end),
                "snapshot": arguments.snapshot,
                "pushed_since": pushed_since,
                "min_stars": arguments.min_stars,
                "max_size_mb": arguments.max_size_mb,
                "authenticated": bool(token),
                "requests": search.requests,
                "cache_hits": search.cache_hits,
            },
            handle,
            indent=1,
        )


if __name__ == "__main__":
    main()
