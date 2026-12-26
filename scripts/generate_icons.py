"""Makes the pictures Android 6 and 7 use for the launcher icon and the start-up screen.

Android 8 and later draw the icon from mipmap-anydpi-v26/ic_launcher.xml instead, but every phone
downloads these files, so keep them small: a launcher icon is 48 dp, never the full-size logo.

    pip install pillow
    python3 scripts/generate_icons.py
"""
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
LOGO = ROOT / 'design_assets/logos/logo_dark_neu_azure.png'
RES = ROOT / 'app/src/main/res'

SIZES = {'mdpi': 48, 'hdpi': 72, 'xhdpi': 96, 'xxhdpi': 144, 'xxxhdpi': 192}


def main():
    logo = Image.open(LOGO).convert('RGB')  # the logo has no transparency

    for density, size in SIZES.items():
        output = RES / f'mipmap-{density}/ic_launcher.webp'
        output.parent.mkdir(exist_ok=True)
        logo.resize((size, size), Image.Resampling.LANCZOS).save(output, lossless=True, quality=100, method=6)
        print(f'{output.relative_to(ROOT)}: {size} px, {output.stat().st_size} bytes')

    # Android 6 and 7 show the logo at full size, 1024 px, while the app starts
    output = RES / 'drawable-nodpi/splash_logo.webp'
    logo.save(output, quality=90, method=6)
    print(f'{output.relative_to(ROOT)}: {logo.width} px, {output.stat().st_size} bytes')


if __name__ == '__main__':
    main()
