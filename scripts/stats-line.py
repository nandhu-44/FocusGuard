import sys


def count(number, one, many):
    return f"<strong>{number:,}</strong> {one if number == 1 else many}"


def line(downloads, stars):
    parts = []
    if downloads >= 100:
        parts.append(count(downloads, "download", "downloads"))
    if stars >= 10:
        parts.append(count(stars, "GitHub star", "GitHub stars"))
    return " · ".join(parts)


if __name__ == "__main__":
    print(line(int(sys.argv[1]), int(sys.argv[2])))
