#!/usr/bin/env python3
# -*- coding: utf-8 -*-
import xml.etree.ElementTree as ET
import os
import sys

if sys.platform == 'win32':
    import io
    sys.stdout = io.TextIOWrapper(sys.stdout.buffer, encoding='utf-8')

def parse_strings_file(filepath):
    """parsestrings.xmlfile，backkeyvaluepairdictionaryandrepeatitem"""
    strings_dict = {}
    duplicates = []
    
    if not os.path.exists(filepath):
        print(f"[X] filenotin: {filepath}")
        return strings_dict, duplicates
    
    try:
        tree = ET.parse(filepath)
        root = tree.getroot()
        
        for string_elem in root.findall('string'):
            name = string_elem.get('name')
            if name:
                if name in strings_dict:
                    duplicates.append(name)
                strings_dict[name] = string_elem.text or ""
                
    except Exception as e:
        print(f"[X] parsefilefailed {filepath}: {e}")
        
    return strings_dict, duplicates

def main():
    repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
    files = {
        'Chinese': os.path.join(repo_root, 'app', 'src', 'main', 'res', 'values', 'strings.xml'),
        '': os.path.join(repo_root, 'app', 'src', 'main', 'res', 'values-en', 'strings.xml'), 
    }
    
    simple_mode = len(sys.argv) > 1 and sys.argv[1] == "--simple"
    
    print("Android Strings.xml checkresult")
    print("=" * 50)
    
    all_data = {}
    all_keys = set()
    all_duplicates = {}
    total_duplicates = 0
    
    for lang, filepath in files.items():
        print(f"currentlyparse {lang}: {filepath}")
        data, duplicates = parse_strings_file(filepath)
        all_data[lang] = data
        all_keys.update(data.keys())
        all_duplicates[lang] = duplicates
        total_duplicates += len(duplicates)
        
        print(f"{lang}: {len(data)} string, {len(duplicates)} repeatitem")
    
    print(f"\n: {len(all_keys)} stringkey")
    print(f"repeatitem: {total_duplicates}")
    
    if not simple_mode:
        print("\n" + "=" * 50)
        print("repeatitem:")
        for lang, duplicates in all_duplicates.items():
            if duplicates:
                print(f"\n[X] {lang} repeatitem ({len(duplicates)}):")
                for dup in duplicates:
                    print(f"   - {dup}")
            else:
                print(f"\n[OK] {lang}: nonerepeatitem")
        
        print("\n" + "=" * 50)
        print("missingitem:")
    
    total_missing = 0
    for lang, data in all_data.items():
        missing = sorted(all_keys - set(data.keys()))
        total_missing += len(missing)
        if missing:
            if simple_mode:
                print(f"[X] {lang}: missingmissing {len(missing)} string")
            else:
                print(f"\n[X] {lang} missingitem ({len(missing)}):")
                categories = {}
                for key in missing:
                    if '_' in key:
                        prefix = key.split('_')[0]
                        if prefix not in categories:
                            categories[prefix] = []
                        categories[prefix].append(key)
                    else:
                        if 'other' not in categories:
                            categories['other'] = []
                        categories['other'].append(key)
                
                for category, keys in sorted(categories.items()):
                    print(f"   [{category}]:")
                    for key in keys[:10]:  # onlyshowfront10，outputthroughlong
                        print(f"     - {key}")
                    if len(keys) > 10:
                        print(f"     ... also {len(keys) - 10} ")
        else:
            if simple_mode:
                print(f"[OK] {lang}: complete")
            else:
                print(f"\n[OK] {lang}: complete")
    
    print(f"\nmissingitem: {total_missing}")
    
    if total_duplicates == 0 and total_missing == 0:
        print("\n[SUCCESS] fileallalreadycompletenonerepeatitem！")
    else:
        print(f"\n[WARNING] alsoneedfix: {total_duplicates} repeatitem + {total_missing} missingitem")

if __name__ == "__main__":
    main()