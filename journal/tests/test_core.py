from django.contrib.auth import get_user_model
from django.test import TestCase, Client


class CoreTests(TestCase):
    @classmethod
    def setUpTestData(cls):
        cls.owner = get_user_model().objects.create_user('owner', password='synthetic-fixture-passphrase')
        cls.other = get_user_model().objects.create_user('other', password='synthetic-fixture-passphrase')

    def setUp(self):
        self.client.force_login(self.owner)

    def make_entry(self, body='今天散步，看见了晚霞。', **extra):
        response = self.client.post('/entries/new/', {'title': '一个平常的傍晚', 'body': body, 'entry_date': '2026-10-08', 'mood': '平静', **extra})
        self.assertEqual(response.status_code, 302, response.content[:1000])
        return response['Location']

    def test_anonymous_private_routes_require_login(self):
        self.client.logout()
        for url in ['/', '/entries/new/', '/entries/1/', '/entries/1/edit/', '/trash/', '/photos/1/', '/export/']:
            with self.subTest(url=url):
                self.assertEqual(self.client.get(url).status_code, 302)

    def test_create_read_edit(self):
        url = self.make_entry()
        self.assertContains(self.client.get(url), '今天散步，看见了晚霞。')
        response = self.client.post(url + 'edit/', {'title': '', 'body': '后来下起了雨。', 'entry_date': '2026-10-07', 'mood': ''})
        self.assertEqual(response.status_code, 302)
        self.assertContains(self.client.get(url), '后来下起了雨。')
        self.assertContains(self.client.get('/'), '后来下起了雨。')

    def test_owner_scope_for_every_object_action(self):
        url = self.make_entry()
        self.client.force_login(self.other)
        self.assertNotContains(self.client.get('/'), '今天散步')
        for suffix in ['', 'edit/', 'delete/', 'restore/']:
            with self.subTest(suffix=suffix):
                self.assertEqual(self.client.get(url + suffix).status_code, 404 if suffix != 'restore/' else 405)
        for suffix in ['edit/', 'delete/', 'restore/']:
            self.assertEqual(self.client.post(url + suffix, {'body': 'overwrite', 'entry_date': '2026-10-08'}).status_code, 404)

    def test_search_month_and_mood(self):
        self.make_entry()
        self.make_entry('春天的花。', title='春日', entry_date='2026-03-02', mood='开心')
        self.assertContains(self.client.get('/?q=晚霞'), '一个平常的傍晚')
        self.assertNotContains(self.client.get('/?q=晚霞'), '春天的花')
        self.assertContains(self.client.get('/?month=2026-03'), '春天的花')
        self.assertNotContains(self.client.get('/?month=2026-03'), '今天散步')
        self.assertContains(self.client.get('/?mood=开心'), '春天的花')
        self.assertNotContains(self.client.get('/?mood=开心'), '今天散步')
        self.assertEqual(self.client.get('/?month=oops').status_code, 200)

    def test_soft_delete_confirm_and_restore(self):
        url = self.make_entry()
        self.assertContains(self.client.get(url + 'delete/'), '移到回收站')
        self.assertContains(self.client.get(url), '今天散步')
        self.assertEqual(self.client.post(url + 'delete/').status_code, 302)
        self.assertEqual(self.client.get(url).status_code, 404)
        self.assertNotContains(self.client.get('/'), '今天散步')
        self.assertContains(self.client.get('/trash/'), '一个平常的傍晚')
        self.assertEqual(self.client.get(url + 'restore/').status_code, 405)
        self.assertEqual(self.client.post(url + 'restore/').status_code, 302)
        self.assertContains(self.client.get(url), '今天散步')

    def test_plain_text_is_escaped(self):
        url = self.make_entry('<script>alert("secret")</script>', title='<img src=x onerror=alert(1)>')
        self.assertContains(self.client.get(url), '&lt;script&gt;')
        self.assertNotContains(self.client.get(url), '<script>alert')
        self.assertNotContains(self.client.get('/'), '<img src=x')

    def test_body_validation_preserves_text(self):
        response = self.client.post('/entries/new/', {'title': '留下标题', 'body': ' ', 'entry_date': '2026-10-08'})
        self.assertEqual(response.status_code, 200)
        self.assertContains(response, '留下标题')
        self.assertContains(response, '写下一点今天的事')

    def test_csrf_required_for_mutations(self):
        secure = Client(enforce_csrf_checks=True)
        secure.force_login(self.owner)
        self.assertEqual(secure.post('/entries/new/', {'body': 'bad'}).status_code, 403)
        self.assertEqual(secure.post('/logout/').status_code, 403)

    def test_logout_post_only(self):
        self.assertEqual(self.client.get('/logout/').status_code, 405)
        self.assertEqual(self.client.post('/logout/').status_code, 302)

    def test_login_cannot_redirect_to_foreign_host(self):
        self.client.logout()
        response = self.client.post('/login/?next=https://evil.example', {'username': 'owner', 'password': 'synthetic-fixture-passphrase'})
        self.assertEqual(response.status_code, 302)
        self.assertEqual(response['Location'], '/')

    def test_private_pages_no_store(self):
        self.assertIn('no-store', self.client.get('/').get('Cache-Control', ''))

    def test_no_public_registration(self):
        self.assertEqual(self.client.get('/signup/').status_code, 404)

    def test_form_has_unsaved_change_and_photo_guidance(self):
        response = self.client.get('/entries/new/')
        for text in ['data-editor', 'draft-status', '照片会移除', '不会自动保存', '取消']:
            self.assertContains(response, text)

    def test_duplicate_submission_is_idempotent(self):
        import uuid
        token = str(uuid.uuid4())
        first = self.client.post('/entries/new/', {'body': '同一次保存', 'entry_date': '2026-10-08', 'submission_key': token})
        second = self.client.post('/entries/new/', {'body': '同一次保存', 'entry_date': '2026-10-08', 'submission_key': token})
        self.assertEqual(first.status_code, 302)
        self.assertEqual(second['Location'], first['Location'])
        from journal.models import Entry
        self.assertEqual(Entry.objects.count(), 1)

    def test_stale_edit_is_rejected_and_text_preserved(self):
        from journal.models import Entry
        url = self.make_entry()
        entry = Entry.objects.get()
        old_revision = entry.updated_at.isoformat()
        self.client.post(url + 'edit/', {'body': '先保存的新内容', 'entry_date': '2026-10-08', 'revision': old_revision})
        response = self.client.post(url + 'edit/', {'body': '另一个窗口未保存的文字', 'entry_date': '2026-10-08', 'revision': old_revision})
        self.assertEqual(response.status_code, 409)
        self.assertContains(response, '另一个窗口未保存的文字', status_code=409)
        self.assertContains(response, '其他窗口', status_code=409)
        entry.refresh_from_db()
        self.assertEqual(entry.body, '先保存的新内容')

    def test_pagination_keeps_filters_and_has_no_duplicates(self):
        from journal.models import Entry
        Entry.objects.bulk_create([Entry(owner=self.owner, body=f'分页内容 {i}', mood='平静') for i in range(15)])
        first = self.client.get('/?mood=平静')
        second = self.client.get('/?mood=平静&page=2')
        self.assertEqual(len(first.context['page']), 12)
        self.assertEqual(len(second.context['page']), 3)
        self.assertContains(first, '下一页')
        self.assertContains(first, 'mood=%E5%B9%B3%E9%9D%99')

    def test_login_is_throttled(self):
        self.client.logout()
        for _ in range(5):
            self.client.post('/login/', {'username': 'owner', 'password': 'wrong-fixture-password'})
        response = self.client.post('/login/', {'username': 'owner', 'password': 'synthetic-fixture-passphrase'})
        self.assertEqual(response.status_code, 429)
        self.assertContains(response, '30 分钟', status_code=429)

    def test_edit_submitted_after_trash_keeps_draft_and_does_not_restore(self):
        from journal.models import Entry
        url = self.make_entry()
        entry = Entry.objects.get()
        revision = entry.updated_at.isoformat()
        self.client.post(url + 'delete/')
        response = self.client.post(url + 'edit/', {'body': '尚未保存的重要文字', 'entry_date': '2026-10-08', 'revision': revision})
        self.assertEqual(response.status_code, 409)
        self.assertContains(response, '尚未保存的重要文字', status_code=409)
        self.assertContains(response, '其他窗口', status_code=409)
        entry.refresh_from_db()
        self.assertIsNotNone(entry.deleted_at)
        self.assertNotEqual(entry.body, '尚未保存的重要文字')
