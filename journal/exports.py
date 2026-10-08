import json
import tempfile
import zipfile
from django.db import transaction
from django.utils import timezone
from .models import Entry


def export_archive(owner):
    output = tempfile.SpooledTemporaryFile(max_size=8 * 1024 * 1024, mode='w+b')
    metadata = {'schema_version': 1, 'exported_at': timezone.now().isoformat(), 'entries': []}
    try:
        with transaction.atomic(), zipfile.ZipFile(output, 'w', compression=zipfile.ZIP_DEFLATED) as archive:
            for entry in Entry.objects.filter(owner=owner).prefetch_related('photos').iterator(chunk_size=100):
                item = {'id': entry.pk, 'title': entry.title, 'body': entry.body, 'entry_date': entry.entry_date.isoformat(), 'mood': entry.mood, 'created_at': entry.created_at.isoformat(), 'updated_at': entry.updated_at.isoformat(), 'deleted_at': entry.deleted_at.isoformat() if entry.deleted_at else None, 'photos': []}
                markdown = f'# {entry.display_title}\n\n日期：{entry.entry_date.isoformat()}\n\n心情：{entry.mood or "未填写"}\n\n'
                if entry.deleted_at:
                    markdown += '状态：回收站\n\n'
                markdown += entry.body + '\n'
                for photo in entry.photos.all():
                    name = f'photos/{photo.pk}.jpg'
                    archive.write(photo.image.path, name)
                    item['photos'].append({'file': name, 'width': photo.width, 'height': photo.height})
                    markdown += f'\n![日记照片](../{name})\n'
                archive.writestr(f'entries/{entry.pk}.md', markdown)
                metadata['entries'].append(item)
            archive.writestr('metadata.json', json.dumps(metadata, ensure_ascii=False, indent=2))
            archive.writestr('README.txt', '简章内容导出（未加密）\n包含本账号全部日记，包括回收站、metadata.json 和处理后的照片。\nentries/ 中的 Markdown 可用文本编辑器阅读。metadata.json 保留时间、心情、回收站状态和照片引用。\n此文件不含账号密码，不能直接恢复整站；整站恢复需使用 backup_journal 管理命令的备份。\n请妥善保存，不要上传到公开仓库或共享目录。\n')
        output.seek(0)
        return output
    except Exception:
        output.close()
        raise
