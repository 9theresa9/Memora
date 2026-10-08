"""Validate bytes, cap decoded size, and rewrite photos without metadata."""
import warnings
from io import BytesIO
from pathlib import Path
from PIL import Image, ImageOps, UnidentifiedImageError
from django.core.exceptions import ValidationError
from django.core.files.base import ContentFile

MAX_BYTES = 8 * 1024 * 1024
MAX_PIXELS = 24_000_000
ALLOWED_FORMATS = {'JPEG', 'PNG', 'WEBP'}


def sanitize_image(upload):
    if Path(upload.name).suffix.lower() in {'.heic', '.heif'}:
        raise ValidationError('暂不支持 HEIC / HEIF，请先转换为 JPEG、PNG 或 WebP。')
    if upload.size > MAX_BYTES:
        raise ValidationError('每张照片不能超过 8 MiB，请缩小后再试。')
    raw = upload.read(MAX_BYTES + 1)
    if len(raw) > MAX_BYTES:
        raise ValidationError('每张照片不能超过 8 MiB，请缩小后再试。')
    try:
        with warnings.catch_warnings():
            warnings.simplefilter('error', Image.DecompressionBombWarning)
            with Image.open(BytesIO(raw)) as image:
                if image.format not in ALLOWED_FORMATS:
                    raise ValidationError('只支持 JPEG、PNG 或 WebP 照片。')
                if image.width * image.height > MAX_PIXELS:
                    raise ValidationError('照片不能超过 2400 万像素，请缩小后再试。')
                if getattr(image, 'n_frames', 1) != 1:
                    raise ValidationError('请上传静态照片，不支持动图。')
                image.verify()
            with Image.open(BytesIO(raw)) as original:
                original.load()
                oriented = ImageOps.exif_transpose(original)
                rgba = oriented.convert('RGBA')
                clean = Image.new('RGB', rgba.size, 'white')
                clean.paste(rgba, mask=rgba.getchannel('A'))
                output = BytesIO()
                clean.save(output, format='JPEG', quality=90, optimize=True)
                return ContentFile(output.getvalue(), name='photo.jpg'), clean.width, clean.height
    except (Image.DecompressionBombError, Image.DecompressionBombWarning):
        raise ValidationError('照片不能超过 2400 万像素，请缩小后再试。') from None
    except (UnidentifiedImageError, OSError, SyntaxError, ValueError):
        raise ValidationError('无法读取这张照片，请选择完整的 JPEG、PNG 或 WebP 文件。') from None
