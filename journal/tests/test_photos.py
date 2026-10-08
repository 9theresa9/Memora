from io import BytesIO
from pathlib import Path
from PIL import Image
from django.core.files.uploadedfile import SimpleUploadedFile
from django.test import TestCase, override_settings
from journal.models import Entry, Photo
from .test_core import CoreTests


def upload(name='photo.jpg', size=(48, 32), fmt='JPEG', exif=False):
    out = BytesIO()
    image = Image.new('RGB', size, '#50677d')
    kwargs = {}
    if exif:
        tags = Image.Exif()
        tags[270] = 'private location metadata'
        kwargs['exif'] = tags
    image.save(out, format=fmt, **kwargs)
    return SimpleUploadedFile(name, out.getvalue(), content_type='image/jpeg')


class PhotoTests(TestCase):
    setUpTestData = CoreTests.__dict__["setUpTestData"]
    setUp = CoreTests.setUp
    def post_photo(self, files):
        return self.client.post('/entries/new/', {'body': '照片里的今天', 'entry_date': '2026-10-08', 'photos': files})

    def test_real_image_is_reencoded_and_private(self):
        response = self.post_photo([upload(exif=True)])
        self.assertEqual(response.status_code, 302)
        self.assertEqual(Photo.objects.count(), 1)
        photo = Photo.objects.get()
        with Image.open(photo.image.path) as stored:
            self.assertFalse(stored.getexif())
            self.assertEqual(stored.size, (48, 32))
            self.assertEqual(stored.format, 'JPEG')
        response = self.client.get(f'/photos/{photo.pk}/')
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response['Content-Type'], 'image/jpeg')
        self.assertIn('no-store', response['Cache-Control'])
        response.close()
        self.client.force_login(self.other)
        self.assertEqual(self.client.get(f'/photos/{photo.pk}/').status_code, 404)
        self.client.logout()
        self.assertEqual(self.client.get(f'/photos/{photo.pk}/').status_code, 302)
        self.assertEqual(self.client.get('/media/' + photo.image.name).status_code, 404)

    def test_invalid_image_bytes_rejected_without_entry(self):
        response = self.post_photo([SimpleUploadedFile('evil.jpg', b'<script>evil</script>', content_type='image/jpeg')])
        self.assertEqual(response.status_code, 200)
        self.assertContains(response, '无法读取')
        self.assertEqual(Entry.objects.count(), 0)

    def test_heic_rejected_with_clear_message(self):
        response = self.post_photo([SimpleUploadedFile('iphone.heic', b'not-a-photo')])
        self.assertEqual(response.status_code, 200)
        self.assertContains(response, 'HEIC')
        self.assertEqual(Photo.objects.count(), 0)

    def test_image_over_8_mib_rejected(self):
        response = self.post_photo([SimpleUploadedFile('large.jpg', b'x' * (8 * 1024 * 1024 + 1))])
        self.assertEqual(response.status_code, 200)
        self.assertContains(response, '8 MiB')
        self.assertEqual(Photo.objects.count(), 0)

    @override_settings(DATA_UPLOAD_MAX_NUMBER_FILES=10)
    def test_more_than_six_images_rejected(self):
        response = self.post_photo([upload(f'{i}.jpg') for i in range(7)])
        self.assertEqual(response.status_code, 200)
        self.assertContains(response, '6 张')
        self.assertEqual(Entry.objects.count(), 0)

    def test_existing_images_count_toward_limit(self):
        response = self.post_photo([upload(f'{i}.jpg') for i in range(6)])
        self.assertEqual(response.status_code, 302)
        response = self.client.post(response['Location'] + 'edit/', {'body': 'edited', 'entry_date': '2026-10-08', 'photos': [upload()]})
        self.assertEqual(response.status_code, 200)
        self.assertContains(response, '6 张')
        self.assertEqual(Photo.objects.count(), 6)
        self.assertEqual(Entry.objects.get().body, '照片里的今天')

    def test_deleted_entry_photo_hidden_until_restore(self):
        response = self.post_photo([upload()])
        photo = Photo.objects.get()
        self.client.post(response['Location'] + 'delete/')
        self.assertEqual(self.client.get(f'/photos/{photo.pk}/').status_code, 404)
        self.client.post(response['Location'] + 'restore/')
        response = self.client.get(f'/photos/{photo.pk}/')
        self.assertEqual(response.status_code, 200)
        response.close()

    def test_unsupported_image_format_rejected(self):
        response = self.post_photo([upload('gif.gif', fmt='GIF')])
        self.assertEqual(response.status_code, 200)
        self.assertContains(response, 'JPEG、PNG 或 WebP')

    def test_pixel_limit_rejected(self):
        # A compact PNG can still expand into an unsafe amount of memory.
        response = self.post_photo([upload('huge.png', size=(5000, 5000), fmt='PNG')])
        self.assertEqual(response.status_code, 200)
        self.assertContains(response, '2400 万像素')
        self.assertEqual(Photo.objects.count(), 0)

# Imported fixture class is not another test suite in this module.
del CoreTests
