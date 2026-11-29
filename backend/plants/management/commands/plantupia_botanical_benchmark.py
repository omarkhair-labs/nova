"""Measure the actual authenticated API against an activated local or staging catalog."""
import json
from statistics import median
from time import perf_counter

from django.contrib.auth import get_user_model
from django.core.management.base import BaseCommand, CommandError
from django.db import connection
from django.urls import reverse
from rest_framework.test import APIRequestFactory, force_authenticate

from plants.botanical.api import BotanicalTaxonomyView
from plants.botanical.resolution import active_release

DEFAULT_TERMS = ("Quercus", "Monstera", "Pothos aureus", "Vachellia", "zzzzzz")


class Command(BaseCommand):
    help = "Benchmark taxonomy API latency and index/storage usage for an activated release. Read-only."

    def add_arguments(self, parser):
        parser.add_argument("--query", action="append", default=[])
        parser.add_argument("--iterations", type=int, default=35)

    def handle(self, *args, **options):
        release = active_release()
        if release is None or not 1 <= options["iterations"] <= 200:
            raise CommandError("An active taxonomy and 1–200 iterations are required.")
        view = BotanicalTaxonomyView.as_view()
        user = get_user_model()(username="local-botanical-benchmark")
        factory = APIRequestFactory()
        path = reverse("plantupia-library-taxonomy")
        rows = []
        plan_query = None

        def capture_sql(execute, sql, params, many, context):
            nonlocal plan_query
            if sql.lstrip().startswith("WITH prefix_hits AS"):
                plan_query = (sql, params)
            return execute(sql, params, many, context)

        for query in options["query"] or DEFAULT_TERMS:
            durations = []
            for iteration in range(options["iterations"] + 1):
                request = factory.get(path, {"q": query}, HTTP_HOST="localhost")
                force_authenticate(request, user)
                with connection.execute_wrapper(capture_sql):
                    start = perf_counter()
                    response = view(request)
                    response.render()
                    elapsed = (perf_counter() - start) * 1000
                if response.status_code != 200:
                    raise CommandError(f"Taxonomy API returned {response.status_code} for {query!r}.")
                if iteration:
                    durations.append(elapsed)
            durations.sort()
            row = {"query": query, "p50_ms": round(median(durations), 2),
                   "p95_ms": round(durations[(95 * len(durations) + 99) // 100 - 1], 2),
                   "results_on_page": len(response.data["results"]), "has_next": bool(response.data["next_cursor"])}
            if connection.vendor == "postgresql" and plan_query:
                with connection.cursor() as cursor:
                    cursor.execute("EXPLAIN (FORMAT JSON) " + plan_query[0], plan_query[1])
                    plan = cursor.fetchone()[0][0]["Plan"]
                    row["indexes"] = used_indexes(plan)
            rows.append(row)
        totals = {}
        if connection.vendor == "postgresql":
            with connection.cursor() as cursor:
                cursor.execute("""
                    SELECT relname, pg_total_relation_size(oid) FROM pg_class
                    WHERE relname IN ('plants_botanicaltaxon', 'plants_botanicaldistribution')
                """)
                totals = dict(cursor.fetchall())
        self.stdout.write(json.dumps({"release": release.version, "iterations": options["iterations"],
                                      "table_and_index_bytes": totals, "api": rows}, ensure_ascii=False))


def used_indexes(plan):
    indexes = [plan["Index Name"]] if "Index Name" in plan else []
    for child in plan.get("Plans", []):
        indexes.extend(used_indexes(child))
    return sorted(set(indexes))
