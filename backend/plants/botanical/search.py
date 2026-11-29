"""Bounded, indexed prefix lookup across scientific and attributed common names."""
from django.db import connection

from .models import BotanicalTaxon
from .taxonomy import ACCEPTED, SPECIES_RANK, normalize_name


def search_taxa(release, term, after, limit=25):
    needle = connection.ops.prep_for_like_query(normalize_name(term)) + "%"
    cursor_filter = "WHERE matches.sort_name > %s OR (matches.sort_name = %s AND matches.target > %s)" if after else ""
    arguments = [release.pk, needle, needle, needle, needle, release.pk, ACCEPTED, SPECIES_RANK]
    if after:
        arguments.extend([after[0], after[0], after[1]])
    with connection.cursor() as cursor:
        cursor.execute(f"""
            WITH prefix_hits AS (
                SELECT CASE WHEN status = 'Accepted' THEN source_id ELSE accepted_id END AS target,
                       normalized AS sort_name
                  FROM plants_botanicaltaxon
                 WHERE release_id = %s AND normalized LIKE %s ESCAPE '\\'
                   AND status IN ('Accepted', 'Synonym', 'Orthographic')
                UNION ALL
                SELECT source_id, normalized
                  FROM plants_botanicalfact
                 WHERE field = 'common_name' AND state = 'sourced' AND normalized LIKE %s ESCAPE '\\'
                UNION ALL
                SELECT wcvp_id, LOWER(common_name)
                  FROM plants_botanicalspecies
                 WHERE wcvp_id IS NOT NULL AND LOWER(common_name) LIKE %s ESCAPE '\\'
                UNION ALL
                SELECT species.wcvp_id, LOWER(alias.name)
                  FROM plants_botanicalspeciesalias AS alias
                  JOIN plants_botanicalspecies AS species ON alias.species_id = species.id
                 WHERE species.wcvp_id IS NOT NULL AND LOWER(alias.name) LIKE %s ESCAPE '\\'
            ), matches AS (
                SELECT target, MIN(sort_name) AS sort_name
                  FROM prefix_hits
                 WHERE target IS NOT NULL
                 GROUP BY target
            )
            SELECT matches.sort_name, matches.target
              FROM matches
              JOIN plants_botanicaltaxon AS accepted ON accepted.release_id = %s
               AND accepted.source_id = matches.target AND accepted.status = %s AND accepted.rank = %s
              {cursor_filter}
             ORDER BY matches.sort_name, matches.target
             LIMIT %s
        """, [*arguments, limit + 1])
        ordered = cursor.fetchall()
    page = ordered[:limit]
    rows = {taxon.source_id: taxon for taxon in BotanicalTaxon.objects.filter(
        release=release, source_id__in=[source_id for _, source_id in page],
    )}
    return [rows[source_id] for _, source_id in page], page[-1] if len(ordered) > limit else None
