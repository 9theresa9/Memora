import uuid
from django import forms
from .images import sanitize_image
from .models import Entry


class MultipleFileInput(forms.ClearableFileInput):
    allow_multiple_selected = True


class MultipleFileField(forms.FileField):
    widget = MultipleFileInput

    def clean(self, data, initial=None):
        if not data:
            return []
        items = data if isinstance(data, (list, tuple)) else [data]
        return [super(MultipleFileField, self).clean(item, initial) for item in items]


class EntryForm(forms.ModelForm):
    photos = MultipleFileField(required=False, label='照片', widget=MultipleFileInput(attrs={'accept': 'image/jpeg,image/png,image/webp'}), help_text='最多 6 张，每张不超过 8 MiB。支持 JPEG、PNG、WebP；HEIC 请先转换。')
    submission_key = forms.UUIDField(required=False, widget=forms.HiddenInput)
    revision = forms.DateTimeField(required=False, widget=forms.HiddenInput)

    def __init__(self, *args, **kwargs):
        super().__init__(*args, **kwargs)
        self.fields['submission_key'].initial = uuid.uuid4()
        if self.instance.pk:
            self.fields['revision'].initial = self.instance.updated_at.isoformat()

    def clean_photos(self):
        uploads = self.cleaned_data.get('photos', [])
        existing = self.instance.photos.count() if self.instance.pk else 0
        if existing + len(uploads) > 6:
            raise forms.ValidationError('每篇日记最多保留 6 张照片。')
        return [sanitize_image(item) for item in uploads]

    class Meta:
        model = Entry
        fields = ['title', 'entry_date', 'mood', 'body']
        labels = {'title': '标题', 'entry_date': '日期', 'mood': '此刻的心情', 'body': '正文'}
        widgets = {
            'title': forms.TextInput(attrs={'placeholder': '给这一天起个名字（可不填）', 'autocomplete': 'off'}),
            'entry_date': forms.DateInput(format='%Y-%m-%d', attrs={'type': 'date'}),
            'mood': forms.TextInput(attrs={'placeholder': '例如：平静、开心、有点累', 'list': 'mood-suggestions', 'autocomplete': 'off'}),
            'body': forms.Textarea(attrs={'placeholder': '发生了什么，或只是此刻的感受……', 'rows': 16}),
        }
        error_messages = {'body': {'required': '写下一点今天的事，再保存吧。'}}
