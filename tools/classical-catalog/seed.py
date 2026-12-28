"""Offline vocabulary: labels/catalogue numbers, never biographical guesses.
This is not the historical database, a list of best artists or fabricated recordings.
IDs of locally curated rows are namespaced; only explicit same-as mappings can unify sources.
"""


def legacy_rows():
    provenance = "Mov curated lexical bootstrap (titles/catalogue numbers only)"

    def person(kind, key, name, aliases, roles=(), birth=None, death=None):
        return dict(
            kind=kind,
            id=key if ":" in key else "local:" + key,
            name=name,
            aliases=aliases.split("|") if aliases else [],
            roles=list(roles),
            birth=birth,
            death=death,
            provenance=[provenance],
        )

    for key, name, aliases in [
        ("wd:Q255", "Ludwig van Beethoven", "Beethoven|贝多芬|貝多芬"),
        ("wd:Q7294", "Johannes Brahms", "Brahms|勃拉姆斯|布拉姆斯"),
        ("wd:Q254", "Wolfgang Amadeus Mozart", "Mozart|莫扎特|莫札特"),
        ("wd:Q1268", "Frédéric Chopin", "Chopin|肖邦|蕭邦"),
        ("local:schubert", "Franz Schubert", "Schubert|舒伯特"),
        ("local:schumann", "Robert Schumann", "Schumann|R. Schumann|罗伯特·舒曼|舒曼"),
        ("local:bruckner", "Anton Bruckner", "Bruckner|布鲁克纳"),
        ("local:bizet", "Georges Bizet", "Bizet|比才"),
        ("local:liszt", "Franz Liszt", "Liszt|李斯特"),
        ("local:scarlatti", "Domenico Scarlatti", "Scarlatti|斯卡拉蒂"),
        ("local:cimarosa", "Domenico Cimarosa", "Cimarosa|奇马罗萨|祈马罗萨"),
    ]:
        r = person("composer", key, name, aliases)
        for period, keys in [
            ("Classical", ("wd:Q254", "local:cimarosa")),
            (
                "Romantic",
                (
                    "wd:Q7294",
                    "wd:Q1268",
                    "local:schubert",
                    "local:schumann",
                    "local:bizet",
                    "local:liszt",
                    "local:bruckner",
                ),
            ),
            ("Baroque", ("local:scarlatti",)),
        ]:
            if key in keys:
                r["period"] = period
        yield r
    # Same historical person can occupy two roles; a matched name alone decides neither.
    for k, name, als, role, b, d, composes in [
        ("schnabel", "Artur Schnabel", "Schnabel|施纳贝尔|施納貝爾", "PIANIST", 1882, 1951, 1),
        (
            "friedberg",
            "Carl Friedberg",
            "Friedberg|卡尔·弗里德贝格|弗里德贝格|卡尔·弗里德堡|弗里德堡|卡爾·弗里德堡",
            "PIANIST",
            1872,
            1955,
            1,
        ),
        ("bodanzky", "Artur Bodanzky", "Bodanzky|Artur Bodansky", "CONDUCTOR", 1877, 1939, 1),
        ("grossmann", "Ferdinand Grossmann", "Ferdinand Grossman", "CONDUCTOR", 1887, 1970, 0),
        (
            "hausegger",
            "Siegmund von Hausegger",
            "Hausegger|Siegmund Hausegger",
            "CONDUCTOR",
            1872,
            1948,
            1,
        ),
        ("friedman", "Ignaz Friedman", "Friedman|伊格纳兹·弗里德曼", "PIANIST", 1882, 1948, 1),
        (
            "horszowski",
            "Mieczysław Horszowski",
            "Mieczyslaw Horszowski|Horszowski",
            "PIANIST",
            1892,
            1993,
            0,
        ),
        ("mengelberg", "Willem Mengelberg", "Mengelberg|门格尔贝格", "CONDUCTOR", 1871, 1951, 1),
        (
            "huberman",
            "Bronisław Huberman",
            "Bronislaw Huberman|Huberman|胡贝尔曼",
            "VIOLINIST",
            1882,
            1947,
            0,
        ),
        ("bovet", "Jeanne Bovet", "Jeanne Bovet", "PIANIST", None, None, 0),
        ("arrau", "Claudio Arrau", "Arrau|阿劳", "PIANIST", 1903, 1991, 1),
        ("klemperer", "Otto Klemperer", "Klemperer|克伦佩勒", "CONDUCTOR", 1885, 1973, 1),
        ("walter", "Bruno Walter", "Walter|布鲁诺·瓦尔特|瓦尔特", "CONDUCTOR", 1876, 1962, 1),
        (
            "arthur-rubinstein",
            "Arthur Rubinstein",
            "Artur Rubinstein|Rubinstein|鲁宾斯坦|阿图尔·鲁宾斯坦",
            "PIANIST",
            1887,
            1982,
            1,
        ),
        (
            "anton-rubinstein",
            "Anton Rubinstein",
            "Rubinstein|鲁宾斯坦|安东·鲁宾斯坦",
            "PIANIST",
            1829,
            1894,
            1,
        ),
        (
            "nikolai-rubinstein",
            "Nikolai Rubinstein",
            "Rubinstein|鲁宾斯坦|尼古拉·鲁宾斯坦",
            "PIANIST",
            1835,
            1881,
            1,
        ),
        ("horowitz", "Vladimir Horowitz", "Horowitz|霍洛维茨|霍洛維茲", "PIANIST", 1903, 1989, 1),
        ("matsuev", "Denis Matsuev", "Matsuev|马祖耶夫", "PIANIST", None, None, 0),
        ("sofronitsky", "Vladimir Sofronitsky", "Sofronitsky|索弗罗尼茨基|索夫罗尼茨基", "PIANIST", 1901, 1961, 0),
        (
            "argerich",
            "Martha Argerich",
            "Argerich|玛塔·阿格里奇|瑪莎·阿格麗希|阿格里奇",
            "PIANIST",
            1941,
            None,
            0,
        ),
        ("ott", "Alice Sara Ott", "Alice Sara Ott|爱丽丝·纱良·奥特|奥特", "PIANIST", 1988, None, 0),
        ("salonen", "Esa-Pekka Salonen", "Salonen|萨洛宁", "CONDUCTOR", 1958, None, 1),
        (
            "schmidt-isserstedt",
            "Hans Schmidt-Isserstedt",
            "Schmidt-Isserstedt|汉斯·施密特-伊塞尔施泰特",
            "CONDUCTOR",
            1900,
            1973,
            0,
        ),
        ("szell", "George Szell", "Szell|塞尔", "CONDUCTOR", 1897, 1970, 0),
        ("tate", "Jeffrey Tate", "Jeffrey Tate|泰特", "CONDUCTOR", 1943, 2017, 0),
        ("weingartner", "Felix Weingartner", "Weingartner|魏因加特纳", "CONDUCTOR", 1863, 1942, 1),
        ("turner", "John Turner", "John Turner|特纳", "PERFORMER", None, None, 0),
        ("loewe", "Carl Loewe", "Carl Loewe|洛维", "VOCALIST", 1796, 1869, 1),
        (
            "stresemann",
            "Wolfgang Stresemann",
            "Wolfgang Stresemann|沃尔夫冈·施特雷泽曼",
            "CONDUCTOR",
            None,
            None,
            0,
        ),
        (
            "toledo-symphony",
            "Toledo Symphony Orchestra",
            "Toledo Symphony|托莱多交响乐团",
            "ORCHESTRA",
            None,
            None,
            0,
        ),
        ("liszt", "Franz Liszt", "Liszt|李斯特", "PIANIST", 1811, 1886, 1),
    ]:
        yield person("performer", k, name, als, [role], b, d)
        if composes:
            yield person("composer", k, name, als, (), b, d)
    for key, comp, cat, name, aliases, genre in [
        ("beethoven-op111", "wd:Q255", "Op.111", "Piano Sonata No. 32", "第32钢琴奏鸣曲", "sonata"),
        (
            "beethoven-op130",
            "wd:Q255",
            "Op.130",
            "String Quartet No. 13",
            "第十三弦乐四重奏",
            "chamber",
        ),
        ("beethoven-op133", "wd:Q255", "Op.133", "Grosse Fuge", "大赋格", "chamber"),
        (
            "brahms-op83",
            "wd:Q7294",
            "Op.83",
            "Piano Concerto No. 2",
            "第二钢琴协奏曲|第2钢琴协奏曲",
            "concerto",
        ),
        (
            "brahms-op90",
            "wd:Q7294",
            "Op.90",
            "Symphony No. 3",
            "第三交响曲|第3交响曲|Symphony No.3",
            "symphony",
        ),
        ("mozart-k387", "wd:Q254", "K.387", "String Quartet in G major, K. 387", "", "chamber"),
        ("mozart-k421", "wd:Q254", "K.421", "String Quartet in D minor, K. 421", "", "chamber"),
        ("mozart-k458", "wd:Q254", "K.458", "String Quartet in B-flat major, K. 458", "", "chamber"),
        (
            "schumann-op54",
            "local:schumann",
            "Op.54",
            "Piano Concerto in A minor",
            "钢琴协奏曲",
            "concerto",
        ),
        ("schubert-d817", "local:schubert", "D.817", "Ungarische Melodie", "匈牙利旋律", "piano"),
        (
            "chopin-op22",
            "wd:Q1268",
            "Op.22",
            "Andante spianato et grande polonaise brillante",
            "",
            "piano",
        ),
    ]:
        yield dict(
            kind="work",
            id="local:" + key,
            name=name,
            composer_id=comp,
            catalog=cat,
            aliases=aliases.split("|") if aliases else [],
            genre=genre,
            provenance=[provenance],
        )
    # Two genuine recording-to-movement links, not two entire performances of Op.111.
    # Recording dates are a range in the source, not a claimed exact concert date.
    for movement, wid, rid in [
        (
            "I. Maestoso – Allegro con brio ed appassionato",
            "88fb51a0-8dac-365d-8e00-055aa97f4d43",
            "cdba2c78-2645-4286-a225-013f2735d415",
        ),
        ("II. Arietta", "607559e1-ac3d-36af-8abc-f9a1756330b6", "08277ab8-b69c-4ba6-b021-461b14be059f"),
    ]:
        url = "https://musicbrainz.org/release/d2e1a47d-e016-4d16-82b1-da98574a473c/disc/10"
        yield dict(
            kind="work",
            id="mb:" + wid,
            name="Piano Sonata No. 32: " + movement,
            aliases=[],
            composer_id="wd:Q255",
            parent_work_id="local:beethoven-op111",
            catalog=None,
            genre="sonata",
            provenance=[url, "https://musicbrainz.org/work/" + wid],
        )
        yield dict(
            kind="recording",
            id="mb:" + rid,
            name=movement,
            work_id="mb:" + wid,
            performer_ids=["local:schnabel"],
            orchestra_id=None,
            year=1932,
            date_begin="1932-01-21",
            date_end="1932-05-07",
            artist_credits=[{"id": "wd:Q255", "name": "Ludwig van Beethoven"}],
            provenance=[url, "https://musicbrainz.org/recording/" + rid],
        )

    yield dict(
        kind="recording",
        id="local:friedberg-toledo-19511102-brahms83",
        name="Brahms Piano Concerto No. 2 · Toledo",
        work_id="local:brahms-op83",
        performer_ids=["local:friedberg", "local:stresemann", "local:toledo-symphony"],
        orchestra_id="local:toledo-symphony",
        year=1951,
        date_begin="1951-11-02",
        date_end="1951-11-02",
        reference_codes=["CF#001"],
        source_ids=["youtube:65EY8YXRdpI"],
        provenance=[
            "https://classical-pianists.net/vii-b/carl-friedberg/chronology/",
            "https://www.thepianofiles.com/carl-friedberg/",
            "https://www.youtube.com/watch?v=65EY8YXRdpI",
        ],
    )


def rows():
    # Preserve the v1 identifiers and original reference recordings; source rows can
    # add aliases/attribution but should never regenerate an artist ID from a name.
    from seed_expanded import expanded_rows

    yield from legacy_rows()
    yield from expanded_rows()
