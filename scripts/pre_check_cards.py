#!/usr/bin/env python3
"""
pre_check_cards.py - 纸牌图片预检工具
遍历指定目录，检查52张牌面图片的命名规范性，
输出缺失/重名/格式错误的详细报告。

标准命名格式: 红桃A.jpg 黑桃K.png 梅花勾.jpg 方块圈.png

用法:
    python pre_check_cards.py <图片目录路径> [--fix] [--export-csv <输出路径>]

选项:
    --fix           自动将非标准命名重命名为标准格式
    --export-csv    将映射表导出为CSV文件
"""

import os
import sys
import csv
import re
import argparse
from pathlib import Path
from typing import Optional

SUIT_MAP = {
    "红桃": "红桃", "红心": "红桃", "红圈": "红桃",
    "方块": "方块", "方片": "方块", "红方": "方块",
    "梅花": "梅花", "草花": "梅花",
    "黑桃": "黑桃", "尖桃": "黑桃", "黑尖": "黑桃",
}

RANK_MAP = {
    "A": "A", "a": "A", "一": "A", "壹": "A", "1": "A", "ace": "A",
    "2": "2", "二": "2", "贰": "2",
    "3": "3", "三": "3", "叁": "3",
    "4": "4", "四": "4", "肆": "4",
    "5": "5", "五": "5", "伍": "5",
    "6": "6", "六": "6", "陆": "6",
    "7": "7", "七": "7", "柒": "7",
    "8": "8", "八": "8", "捌": "8",
    "9": "9", "九": "9", "玖": "9",
    "10": "10", "十": "10", "拾": "10",
    "J": "勾", "j": "勾", "钩": "勾", "丁": "勾", "jack": "勾", "11": "勾",
    "Q": "圈", "q": "圈", "皮蛋": "圈", "queen": "圈", "12": "圈",
    "K": "K", "k": "K", "老K": "K", "凯": "K", "王": "K", "king": "K", "13": "K",
}

ALL_SUITS = ["红桃", "方块", "梅花", "黑桃"]
ALL_RANKS = ["A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "勾", "圈", "K"]
ALL_STANDARD = {f"{suit}{rank}" for suit in ALL_SUITS for rank in ALL_RANKS}

IMAGE_EXT_PATTERN = re.compile(r".*\.(jpg|jpeg|png|webp|bmp|gif)$", re.IGNORECASE)

SUIT_PREFIXES = {
    "红桃": ["红桃", "红心", "heart", "ht_", "redheart"],
    "方块": ["方块", "方片", "diamond", "fk_", "fangpian"],
    "梅花": ["梅花", "草花", "club", "mh_", "caohua"],
    "黑桃": ["黑桃", "尖桃", "spade", "sp_", "jiantao"],
}

RANK_SUFFIXES = {
    "A": ["a", "1", "ace"],
    "2": ["2"],
    "3": ["3"],
    "4": ["4"],
    "5": ["5"],
    "6": ["6"],
    "7": ["7"],
    "8": ["8"],
    "9": ["9"],
    "10": ["10"],
    "勾": ["j", "11", "jack"],
    "圈": ["q", "12", "queen"],
    "K": ["k", "13", "king"],
}


def parse_card_from_chinese(text: str) -> Optional[tuple]:
    text = text.strip()
    if not text:
        return None

    for std_name in ALL_STANDARD:
        if text == std_name:
            suit = std_name[:2]
            rank = std_name[2:]
            return (suit, rank)

    suit = None
    remaining = text
    for cn, std in SUIT_MAP.items():
        if text.startswith(cn):
            suit = std
            remaining = text[len(cn):].strip()
            break
    if suit is None:
        return None

    rank = RANK_MAP.get(remaining)
    if rank is None:
        return None

    return (suit, rank)


def guess_card_from_filename(filename: str) -> Optional[tuple]:
    name_without_ext = os.path.splitext(filename)[0]

    for std_name in ALL_STANDARD:
        if name_without_ext == std_name:
            suit = std_name[:2]
            rank = std_name[2:]
            return (suit, rank)

    lower = name_without_ext.lower()

    parts = re.split(r"[_\-\s.]+", lower, maxsplit=1)
    if len(parts) >= 2:
        suit_part, rank_part = parts[0], parts[1]
        for suit_cn, prefixes in SUIT_PREFIXES.items():
            if suit_part in [p.lower() for p in prefixes]:
                for rank_cn, suffixes in RANK_SUFFIXES.items():
                    if rank_part in suffixes:
                        return (suit_cn, rank_cn)

    for suit_cn, prefixes in SUIT_PREFIXES.items():
        for prefix in prefixes:
            if lower.startswith(prefix.lower()):
                rest = lower[len(prefix):].lstrip("_-. ")
                for rank_cn, suffixes in RANK_SUFFIXES.items():
                    if rest in suffixes:
                        return (suit_cn, rank_cn)

    return None


def standard_filename(suit: str, rank: str, ext: str = "jpg") -> str:
    ext = ext.lstrip(".")
    return f"{suit}{rank}.{ext}"


def scan_directory(directory: str) -> dict:
    dir_path = Path(directory)
    if not dir_path.exists() or not dir_path.is_dir():
        return {
            "error": f"目录不存在: {directory}",
            "files": [],
            "total": 0,
            "standard": {},
            "non_standard": [],
            "missing": set(ALL_STANDARD),
            "duplicates": {},
            "format_errors": [],
        }

    image_files = [
        f for f in dir_path.iterdir()
        if f.is_file() and IMAGE_EXT_PATTERN.search(f.name)
    ]

    standard_files = {}
    non_standard = []
    format_errors = []

    for f in image_files:
        name_without_ext = os.path.splitext(f.name)[0]

        if name_without_ext in ALL_STANDARD:
            if name_without_ext in standard_files:
                format_errors.append({
                    "file": f.name,
                    "reason": f"重复牌面: {name_without_ext} (已有 {standard_files[name_without_ext]})"
                })
            else:
                standard_files[name_without_ext] = f.name
        else:
            guessed = guess_card_from_filename(f.name)
            non_standard.append({
                "file": f.name,
                "path": str(f),
                "guessed_card": f"{guessed[0]}{guessed[1]}" if guessed else None,
            })

    found_cards = set(standard_files.keys())
    for ns in non_standard:
        if ns["guessed_card"]:
            found_cards.add(ns["guessed_card"])

    missing = ALL_STANDARD - found_cards

    card_counts = {}
    for name in standard_files:
        card_counts[name] = card_counts.get(name, 0) + 1
    for ns in non_standard:
        if ns["guessed_card"]:
            card_counts[ns["guessed_card"]] = card_counts.get(ns["guessed_card"], 0) + 1

    duplicates = {k: v for k, v in card_counts.items() if v > 1}

    return {
        "error": None,
        "files": [f.name for f in image_files],
        "total": len(image_files),
        "standard": standard_files,
        "non_standard": non_standard,
        "missing": missing,
        "duplicates": duplicates,
        "format_errors": format_errors,
    }


def print_report(report: dict):
    if report["error"]:
        print(f"\n❌ 错误: {report['error']}")
        return

    print("\n" + "=" * 60)
    print("  纸牌图片预检报告")
    print("=" * 60)
    print(f"\n📊 总计: {report['total']} 张图片")
    print(f"   ✅ 标准命名: {len(report['standard'])} 张")
    print(f"   ⚠️  非标准命名: {len(report['non_standard'])} 张")
    print(f"   ❌ 缺失牌面: {len(report['missing'])} 张")
    print(f"   🔁 重复牌面: {len(report['duplicates'])} 张")
    print(f"   📄 格式错误: {len(report['format_errors'])} 张")

    if report["missing"]:
        print(f"\n❌ 缺失牌面 ({len(report['missing'])} 张):")
        for card in sorted(report["missing"]):
            print(f"   - {card}")

    if report["non_standard"]:
        print(f"\n⚠️  非标准命名文件 ({len(report['non_standard'])} 张):")
        for ns in report["non_standard"]:
            guessed = ns["guessed_card"] or "无法识别"
            print(f"   {ns['file']} → {guessed}")

    if report["duplicates"]:
        print(f"\n🔁 重复牌面:")
        for card, count in report["duplicates"].items():
            print(f"   {card}: {count} 张")

    if report["format_errors"]:
        print(f"\n📄 格式错误:")
        for err in report["format_errors"]:
            print(f"   {err['file']}: {err['reason']}")

    coverage = (52 - len(report["missing"])) / 52 * 100
    print(f"\n📈 牌面覆盖率: {coverage:.1f}% ({52 - len(report['missing'])}/52)")

    if coverage == 100 and not report["non_standard"]:
        print("\n✅ 所有牌面齐全且命名规范！")
    elif coverage == 100:
        print("\n⚠️  所有牌面齐全，但部分文件需要重命名。使用 --fix 自动修复。")
    else:
        print("\n❌ 存在缺失牌面，请补充图片后重试。")

    print("=" * 60)


def fix_naming(directory: str, report: dict) -> list:
    fixes = []
    dir_path = Path(directory)
    used_names = set(report["standard"].keys())

    for ns in report["non_standard"]:
        if not ns["guessed_card"]:
            fixes.append((ns["file"], None, "无法识别牌面，跳过"))
            continue

        old_path = dir_path / ns["file"]
        if not old_path.exists():
            fixes.append((ns["file"], None, "文件不存在，跳过"))
            continue

        suit, rank = ns["guessed_card"][:2], ns["guessed_card"][2:]
        ext = os.path.splitext(ns["file"])[1].lstrip(".")
        new_name = standard_filename(suit, rank, ext)

        if ns["guessed_card"] in used_names:
            fixes.append((ns["file"], None, f"目标名称已存在: {new_name}"))
            continue

        new_path = dir_path / new_name
        try:
            old_path.rename(new_path)
            used_names.add(ns["guessed_card"])
            fixes.append((ns["file"], new_name, "成功"))
        except OSError as e:
            fixes.append((ns["file"], None, f"重命名失败: {e}"))

    return fixes


def export_csv(directory: str, report: dict, output_path: str):
    dir_path = Path(directory)
    rows = []

    for standard_name, filename in report["standard"].items():
        full_path = str(dir_path / filename)
        rows.append((filename, standard_name, full_path))

    for ns in report["non_standard"]:
        full_path = ns["path"]
        standard_name = ns["guessed_card"] or "UNKNOWN"
        rows.append((ns["file"], standard_name, full_path))

    with open(output_path, "w", newline="", encoding="utf-8-sig") as f:
        writer = csv.writer(f)
        writer.writerow(["原文件名", "标准名", "物理路径"])
        for row in rows:
            writer.writerow(row)

    print(f"✅ 映射表已导出: {output_path} ({len(rows)} 条记录)")


def main():
    parser = argparse.ArgumentParser(description="纸牌图片预检工具")
    parser.add_argument("directory", help="图片目录路径")
    parser.add_argument("--fix", action="store_true", help="自动修复非标准命名")
    parser.add_argument("--export-csv", metavar="PATH", help="导出映射表CSV文件路径")
    args = parser.parse_args()

    report = scan_directory(args.directory)
    print_report(report)

    if report["error"]:
        sys.exit(1)

    if args.fix and report["non_standard"]:
        print("\n🔧 正在修复命名...")
        fixes = fix_naming(args.directory, report)
        success = sum(1 for _, _, status in fixes if status == "成功")
        failed = sum(1 for _, _, status in fixes if status != "成功")
        print(f"   ✅ 成功: {success}")
        print(f"   ❌ 失败: {failed}")
        for old, new, status in fixes:
            if status != "成功":
                print(f"   {old}: {status}")
            else:
                print(f"   {old} → {new}")

        print("\n🔄 重新扫描...")
        report = scan_directory(args.directory)
        print_report(report)

    if args.export_csv:
        export_csv(args.directory, report, args.export_csv)


if __name__ == "__main__":
    main()
