#!/usr/bin/env bash
# The Milky Way population: the largest objects of every category, the real astronomy.
# The base lives next to src/ (the example's own storage folder).
#
# NOT idempotent by design (Q10 in MODEL-QUESTIONS.md: the name indexes are non-unique,
# a re-run would silently duplicate every record) — the script refuses an existing base.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
JAR="$HERE/target/solar-system.jar"
export SOLAR_DATA="$HERE/storage"

[ -f "$JAR" ] || { echo "no jar at $JAR — run: mvn -q clean package" >&2; exit 1; }
if [ -d "$SOLAR_DATA" ]; then
    echo "refusing: $SOLAR_DATA already exists — the population is not idempotent (Q10)" >&2
    exit 1
fi

run() { java -jar "$JAR" "$@" >/dev/null; }

# ── the hierarchy ────────────────────────────────────────────────────────────────
run add-universe "The Universe" --age 13.8
run add-cluster "Local Group" --universe "The Universe"
run add-galaxy "Milky Way" --cluster "Local Group" --type BARRED_SPIRAL --stars 200000000000 --diam 100
run add-blackhole "Sagittarius A*" --galaxy "Milky Way" --id BH-SgrA --mass 4300000

# ── the stars ────────────────────────────────────────────────────────────────────
run add-star Sol --spec G2V --mass 1.989e30 --radius 696000 --temp 5772 --lum 1.0 --age 4.6
run add-star "Rigil Kentaurus" --spec G2V --mass 2.19e30 --radius 849000 --temp 5790 --lum 1.52 --age 5.3
run add-star Toliman --spec K1V --mass 1.81e30 --radius 606000 --temp 5260 --lum 0.50 --age 5.3
run add-star "Proxima Centauri" --spec M5.5Ve --mass 2.43e29 --radius 107000 --temp 3042 --lum 0.0017 --age 4.85
run add-star "Sirius A" --spec A1V --mass 4.13e30 --radius 1189000 --temp 9940 --lum 25.4 --age 0.24
run add-star "Sirius B" --spec DA2 --mass 2.02e30 --radius 5800 --temp 25000 --lum 0.056 --age 0.23
run add-star "TRAPPIST-1" --spec M8V --mass 1.57e29 --radius 81000 --temp 2566 --lum 0.00055 --age 7.6
run add-star Betelgeuse --spec M1-2Ia-ab --mass 2.4e31 --radius 532000000 --temp 3600 --lum 126000 --age 0.01
run add-star "UY Scuti" --spec M4Ia --mass 2.0e31 --radius 1183000000 --temp 3365 --lum 340000 --age 0.005
run add-star "HR 8799" --spec A5V --mass 2.98e30 --radius 933000 --temp 7480 --lum 4.9 --age 0.03

# ── the systems and their stars (the binaries ride the list: Alpha Cen = the triple) ──
run add-system "Solar System" --galaxy "Milky Way"
run add-system "Alpha Centauri" --galaxy "Milky Way"
run add-system "Sirius System" --galaxy "Milky Way"
run add-system "TRAPPIST-1 System" --galaxy "Milky Way"
run add-system "Betelgeuse System" --galaxy "Milky Way"
run add-system "UY Scuti System" --galaxy "Milky Way"
run add-system "HR 8799 System" --galaxy "Milky Way"
run add-star-to-system Sol --system "Solar System"
run add-star-to-system "Rigil Kentaurus" --system "Alpha Centauri"
run add-star-to-system Toliman --system "Alpha Centauri"
run add-star-to-system "Proxima Centauri" --system "Alpha Centauri"
run add-star-to-system "Sirius A" --system "Sirius System"
run add-star-to-system "Sirius B" --system "Sirius System"
run add-star-to-system "TRAPPIST-1" --system "TRAPPIST-1 System"
run add-star-to-system Betelgeuse --system "Betelgeuse System"
run add-star-to-system "UY Scuti" --system "UY Scuti System"
run add-star-to-system "HR 8799" --system "HR 8799 System"

# ── the planets (the planets bind to the SPECIFIC star: Proxima b → Proxima, not the system) ──
run add-planet Jupiter --star Sol --type GAS_GIANT --au 5.20 --mass 1.898e27 --radius 69911 --ecc 0.0489 --rings true --period 4333
run add-planet Saturn --star Sol --type GAS_GIANT --au 9.58 --mass 5.683e26 --radius 58232 --ecc 0.0565 --rings true --period 10759
run add-planet Uranus --star Sol --type ICE_GIANT --au 19.20 --mass 8.681e25 --radius 25362 --ecc 0.0472 --rings true --period 30687 --year 1781
run add-planet Neptune --star Sol --type ICE_GIANT --au 30.05 --mass 1.024e26 --radius 24622 --ecc 0.0086 --rings true --period 60190 --year 1846
run add-planet Earth --star Sol --type TERRESTRIAL --au 1.00 --mass 5.972e24 --radius 6371 --ecc 0.0167 --rings false --period 365.25
run add-planet Pluto --star Sol --type DWARF --au 39.48 --mass 1.303e22 --radius 1188 --ecc 0.2488 --rings false --period 90560 --year 1930
run add-planet "TRAPPIST-1b" --star "TRAPPIST-1" --type TERRESTRIAL --au 0.0115 --mass 8.19e24 --radius 7110
run add-planet "TRAPPIST-1c" --star "TRAPPIST-1" --type TERRESTRIAL --au 0.0158 --mass 7.28e24 --radius 6980
run add-planet "TRAPPIST-1e" --star "TRAPPIST-1" --type TERRESTRIAL --au 0.0292 --mass 4.13e24 --radius 5920
run add-planet "HR 8799b" --star "HR 8799" --type GAS_GIANT --au 68 --mass 1.20e28 --radius 84000
run add-planet "HR 8799c" --star "HR 8799" --type GAS_GIANT --au 38 --mass 1.50e28 --radius 87000
run add-planet "Proxima Centauri b" --star "Proxima Centauri" --type TERRESTRIAL --au 0.0485 --mass 2.15e24 --radius 6740

# ── the moons (the largest of Sol's system; the exomoons stay unconfirmed — none invented) ──
run add-moon Ganymede --planet Jupiter --radius 2634 --orb 1070400 --period 7.15 --year 1610
run add-moon Titan --planet Saturn --radius 2575 --orb 1221870 --period 15.95 --year 1655
run add-moon Callisto --planet Jupiter --radius 2410 --orb 1882700 --period 16.69 --year 1610
run add-moon Io --planet Jupiter --radius 1822 --orb 421700 --period 1.77 --year 1610
run add-moon Luna --planet Earth --radius 1737 --orb 384400 --period 27.32
run add-moon Europa --planet Jupiter --radius 1561 --orb 671100 --period 3.55 --year 1610
run add-moon Triton --planet Neptune --radius 1353 --orb 354759 --period 5.88 --year 1846
run add-moon Titania --planet Uranus --radius 789 --orb 435900 --period 8.71 --year 1787
run add-moon Rhea --planet Saturn --radius 764 --orb 527100 --period 4.52 --year 1672
run add-moon Charon --planet Pluto --radius 606 --orb 19591 --period 6.39 --year 1978

# ── the belts and their largest residents ────────────────────────────────────────
run add-belt "Main Belt" --star Sol --inner 2.2 --outer 3.2 --count 1000000
run add-belt "Kuiper Belt" --star Sol --inner 30 --outer 50 --count 100000000
run add-asteroid Ceres --belt "Main Belt" --spectral C --radius 470 --year 1801 --rotation 9.07
run add-asteroid Vesta --belt "Main Belt" --spectral S --radius 262 --year 1807 --rotation 5.34
run add-asteroid Pallas --belt "Main Belt" --spectral C --radius 256 --year 1802 --rotation 7.81
run add-asteroid Hygiea --belt "Main Belt" --spectral C --radius 217 --year 1849 --rotation 13.8

# ── the comets (the interstellar ones carry no star and no aphelion) ─────────────
run add-comet Halley --class PERIODIC --star Sol --nucleus 5.5 --peri 0.586 --aph 35.1 --period 75.3 --year 1682
run add-comet "Hale-Bopp" --class LONG_PERIOD --star Sol --nucleus 30 --peri 0.914 --aph 370 --period 2533 --year 1995
run add-comet Oumuamua --class INTERSTELLAR --nucleus 0.2 --peri 0.255 --year 2017
run add-comet Borisov --class INTERSTELLAR --nucleus 0.5 --peri 2.006 --year 2019

echo "The Milky Way is populated: $SOLAR_DATA"
