import uuid
from django.conf import settings
from django.db import models
from django.utils import timezone


class Entry(models.Model):
    submission_key = models.UUIDField(default=uuid.uuid4, unique=True, editable=False)
    owner = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE)
    title = models.CharField(max_length=160, blank=True)
    body = models.TextField(max_length=100000)
    entry_date = models.DateField(default=timezone.localdate)
    mood = models.CharField(max_length=32, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)
    updated_at = models.DateTimeField(auto_now=True)
    deleted_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        ordering = ['-entry_date', '-created_at', '-id']
        indexes = [models.Index(fields=['owner', 'deleted_at', '-entry_date'])]

    @property
    def display_title(self):
        return self.title or self.entry_date.strftime('%Y年%m月%d日')


def photo_path(instance, filename):
    return f'{instance.entry.owner_id}/{uuid.uuid4().hex}.jpg'


class Photo(models.Model):
    entry = models.ForeignKey(Entry, on_delete=models.CASCADE, related_name='photos')
    image = models.FileField(upload_to=photo_path)
    width = models.PositiveIntegerField()
    height = models.PositiveIntegerField()
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ['id']
