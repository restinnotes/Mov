"""Human-reviewed, replayable inputs for the APK and the larger static directory.

People include source labels + ordinary title spellings. No popularity cutoff applies
to the full catalog importer. These source rows identify works/people, never recordings.
"""

import csv

from protocol import HERE
from sources import OPENOPUS_URL


def tsv(name):
    with (HERE / "data" / name).open(encoding="utf-8", newline="") as f:
        yield from csv.DictReader(f, delimiter="\t")


def expanded_rows():
    roles = {
        "D": "CONDUCTOR", "P": "PIANIST", "V": "VIOLINIST", "L": "CELLIST",
        "O": "ORCHESTRA", "E": "ENSEMBLE", "I": "INSTITUTION",
    }
    for p in tsv("core-people.tsv"):
        codes = p["roles"].split(",")
        raw = dict(
            id="local:" + p["id"], name=p["name"],
            aliases=p["aliases"].split(";") if p["aliases"] else [],
            provenance=["https://www.wikidata.org/wiki/" + p["wikidata"]],
            same_as=["wd:" + p["wikidata"]],
        )
        if p["musicbrainz"]:
            raw["same_as"].append("mb:" + p["musicbrainz"])
        if p["openopus"]:
            raw["same_as"].append(p["openopus"])
            raw["provenance"].append(OPENOPUS_URL)
        for key in ("birth", "death"):
            if p[key]:
                raw[key] = int(p[key])
        if p["period"]:
            raw["period"] = p["period"]
        if "C" in codes:
            yield dict(raw, kind="composer")
        if any(c != "C" for c in codes):
            yield dict(raw, kind="performer", roles=[roles[c] for c in codes if c != "C"])

    for w in tsv("core-works.tsv"):
        row = dict(
            kind="work", id="local:" + w["id"], composer_id=w["composer"],
            name=w["title"], aliases=w["aliases"].split(";") if w["aliases"] else [],
            catalog=w["catalog"] or None, genre=w["genre"], same_as=[w["openopus_id"]],
            provenance=[OPENOPUS_URL],
        )
        # Mark the shared opus as a candidate for *all* its indexed members. An
        # explicit "no." separator survives v1 normalization; "Op.2/1" would
        # otherwise key-collide with the unrelated Op.21.
        if " no." in w["catalog"]:
            row["catalogs"] = [w["catalog"].split(" no.", 1)[0]]
        if w["member_count"]:
            row["member_count"] = int(w["member_count"])
            row["provenance"].append("https://www.henle.de/Nocturnes/HN-233")
        if row["id"] in {f"local:bach-bwv{n}" for n in range(806, 812)}:
            # Solo-keyboard score distinguishes a pianist credit from a conductor here;
            # this does not assert a piano recording or exclude harpsichord performances.
            row["solo_role"] = "pianist"
            row["provenance"].append("https://www.henle.de/en/English-Suites-BWV-806-811/HN-1595")
        yield row

    # Sets are legitimate broad listening labels. Their title is not evidence for a
    # track within the set or for a particular edition (e.g. which Haydn version).
    for key, comp, name, aliases, genre, catalog, source in [
        ("chopin-ballades", "wd:Q1268", "Four Ballades", ["4 Ballades", "四首叙事曲"], "collection", None,
         "https://www.henle.de/en/Ballades/HN-862"),
        ("bach-english-suites", "local:bach", "Six English Suites", ["6 English Suite", "6 English Suites",
         "英国组曲集", "六首英国组曲"], "collection", None, "https://www.henle.de/en/English-Suites-BWV-806-811/HN-1595"),
        ("haydn-seven-last-words", "local:haydn", "The Seven Last Words of Christ",
         ["临终七言", "十架七言", "十字架上最后的七句话"], "sacred", None,
         "https://www.henle.de/us/The-Seven-Last-Words-of-Christ-Arrangement-for-Piano/HN-967"),
        ("michael-haydn-mh155", "local:michael-haydn", "Requiem in C minor", ["C小调安魂曲"], "sacred", "MH 155",
         "https://www.carus-verlag.com/en/digital-choral-music-publications/johann-michael-haydn-requiem-in-c-minor-5032100.html"),
        ("michael-haydn-mh838", "local:michael-haydn", "Requiem in B-flat major", ["降B大调安魂曲"], "sacred", "MH 838",
         "https://www.carus-verlag.com/en/music-scores-and-recordings/johann-michael-haydn-requiem-in-b-5483800.html"),
    ]:
        yield dict(kind="work", id="local:" + key, composer_id=comp, name=name,
                   aliases=aliases, genre=genre, catalog=catalog, provenance=[source])
