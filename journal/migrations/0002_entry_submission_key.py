import uuid
from django.db import migrations, models


def fill_unique_keys(apps, schema_editor):
    Entry = apps.get_model('journal', 'Entry')
    for entry in Entry.objects.using(schema_editor.connection.alias).all().iterator():
        entry.submission_key = uuid.uuid4()
        entry.save(update_fields=['submission_key'])


class Migration(migrations.Migration):
    dependencies = [('journal', '0001_initial')]
    operations = [
        migrations.AddField(model_name='entry', name='submission_key', field=models.UUIDField(null=True, editable=False)),
        migrations.RunPython(fill_unique_keys, migrations.RunPython.noop),
        migrations.AlterField(model_name='entry', name='submission_key', field=models.UUIDField(default=uuid.uuid4, editable=False, unique=True)),
    ]
