"""Compile the installed overlay's actual split function against synthetic surfaces."""
import argparse
from pathlib import Path
import subprocess

parser = argparse.ArgumentParser()
parser.add_argument("header", type=Path)
parser.add_argument("clang")
args = parser.parse_args()
text = args.header.read_text(encoding="utf-8")
start = text.index("static inline int ov_band(")
body = text[start:text.index("\n}",start)+2].replace("static inline int", "constexpr int")
# Only the explicit halves mode is under test. A non-Fold device must keep it.
body = body.replace('getenv("DIVAMIX_BOOK_FOLD")', "fold").replace('getenv("DIVAMIX_HALVES")', "true")
body = body.replace("float *bh)", "float *bh, bool fold)")
test = """
#define dm_external_active() false
#define ov_split_on() false
#define OV_SPLIT_ASPECT 1
#define OV_BAND_MIN_MM 1
#define dm_overlay_dpi() 0
#define ov_band_face_mm(w,h,d) 0
""" + body + """
constexpr bool split(float w,float h,bool fold=true){
    float y=0,b=0;
    int result=ov_band(w,h,&y,&b,fold);
    return result && y==h/2 && b==h/2;
}
static_assert(!split(816,2260));
static_assert(!split(2260,816));
static_assert(split(1768,2208));
static_assert(split(2208,1768));
static_assert(split(2260,816,false));
"""
subprocess.run([args.clang,"-x","c++","-std=c++17","-fsyntax-only","-"],input=test,text=True,check=True)
print("Five split layout checks passed.")
