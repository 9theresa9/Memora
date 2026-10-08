import calendar
from datetime import datetime
from django.contrib import messages
from django.contrib.auth.decorators import login_required
from django.core.paginator import Paginator
from django.db import IntegrityError, transaction
from django.db.models import Q
from django.http import Http404, FileResponse
from django.shortcuts import get_object_or_404, redirect, render
from django.utils import timezone
from django.views.decorators.http import require_http_methods, require_POST
from .forms import EntryForm
from .models import Entry, Photo


def owned_entries(request, deleted=False):
    return Entry.objects.filter(owner=request.user, deleted_at__isnull=not deleted)


@login_required
def timeline(request):
    entries = owned_entries(request).prefetch_related('photos')
    q, month, mood = (request.GET.get(k, '').strip() for k in ('q', 'month', 'mood'))
    moods = list(entries.exclude(mood='').order_by('mood').values_list('mood', flat=True).distinct())
    if q:
        entries = entries.filter(Q(title__icontains=q) | Q(body__icontains=q))
    filter_error = ''
    if month:
        try:
            parsed = datetime.strptime(month, '%Y-%m')
            if parsed.strftime('%Y-%m') != month:
                raise ValueError
            entries = entries.filter(entry_date__range=(parsed.date(), parsed.replace(day=calendar.monthrange(parsed.year, parsed.month)[1]).date()))
        except ValueError:
            filter_error = '月份格式不正确，请重新选择。'
    if mood:
        entries = entries.filter(mood=mood)
    page = Paginator(entries, 12).get_page(request.GET.get('page'))
    params = request.GET.copy()
    params.pop('page', None)
    return render(request, 'journal/timeline.html', {'page': page, 'q': q, 'month': month, 'mood': mood, 'moods': moods, 'filter_error': filter_error, 'query_string': params.urlencode(), 'today': timezone.localdate()})


@login_required
@require_http_methods(['GET', 'POST'])
def create(request):
    form = EntryForm(request.POST or None, request.FILES or None)
    if request.method == 'POST' and form.is_valid():
        token = form.cleaned_data.get('submission_key')
        prior = Entry.objects.filter(owner=request.user, submission_key=token).first() if token else None
        if prior:
            return redirect('journal:trash' if prior.deleted_at else 'journal:detail', **({} if prior.deleted_at else {'pk': prior.pk}))
        try:
            if token:
                form.instance.submission_key = token
            entry = save_entry(form, request.user)
        except IntegrityError:
            prior = Entry.objects.filter(owner=request.user, submission_key=token, deleted_at__isnull=True).first()
            if prior:
                return redirect('journal:detail', pk=prior.pk)
            form.add_error(None, '这次保存的标识已失效，请重新打开写作页。')
            return render(request, 'journal/form.html', {'form': form}, status=409)
        messages.success(request, '已保存。这一刻，留在这里了。')
        return redirect('journal:detail', pk=entry.pk)
    return render(request, 'journal/form.html', {'form': form})


@login_required
def detail(request, pk):
    entry = get_object_or_404(owned_entries(request).prefetch_related('photos'), pk=pk)
    return render(request, 'journal/detail.html', {'entry': entry})


@login_required
@require_http_methods(['GET', 'POST'])
def edit(request, pk):
    # Preserve a submitted draft if another tab trashed this owner's entry.
    # GET still hides trashed entries; other owners always get 404.
    queryset = Entry.objects.filter(owner=request.user) if request.method == 'POST' else owned_entries(request)
    entry = get_object_or_404(queryset, pk=pk)
    form = EntryForm(request.POST or None, request.FILES or None, instance=entry)
    if request.method == 'POST' and form.is_valid():
        try:
            save_entry(form, request.user)
        except StaleEntry:
            form.add_error(None, '这篇日记已在其他窗口修改或移到回收站。为避免覆盖，你的文字还留在下方；请先复制，再重新打开最新版本。')
            return render(request, 'journal/form.html', {'form': form, 'entry': entry}, status=409)
        messages.success(request, '修改已保存。')
        return redirect('journal:detail', pk=entry.pk)
    return render(request, 'journal/form.html', {'form': form, 'entry': entry})


@login_required
@require_http_methods(['GET', 'POST'])
def delete(request, pk):
    entry = get_object_or_404(owned_entries(request), pk=pk)
    if request.method == 'POST':
        entry.deleted_at = timezone.now()
        entry.save(update_fields=['deleted_at', 'updated_at'])
        messages.success(request, '已移到回收站，随时可以恢复。')
        return redirect('journal:timeline')
    return render(request, 'journal/delete.html', {'entry': entry})


@login_required
def trash(request):
    page = Paginator(owned_entries(request, deleted=True), 12).get_page(request.GET.get('page'))
    return render(request, 'journal/trash.html', {'page': page})


@login_required
@require_POST
def restore(request, pk):
    entry = get_object_or_404(owned_entries(request, deleted=True), pk=pk)
    entry.deleted_at = None
    entry.save(update_fields=['deleted_at', 'updated_at'])
    messages.success(request, '这篇日记已恢复。')
    return redirect('journal:detail', pk=entry.pk)


@login_required
def photo(request, pk):
    photo = get_object_or_404(Photo.objects.select_related('entry'), pk=pk, entry__owner=request.user, entry__deleted_at__isnull=True)
    try:
        stream = photo.image.open('rb')
    except FileNotFoundError:
        raise Http404 from None
    return FileResponse(stream, content_type='image/jpeg', filename=f'photo-{photo.pk}.jpg')


@login_required
@require_http_methods(['GET', 'POST'])
def export(request):
    if request.method == 'POST':
        from .exports import export_archive
        try:
            archive = export_archive(request.user)
        except OSError:
            messages.error(request, '导出未完成，可能有照片文件缺失或磁盘空间不足。请检查服务器后重试。')
        else:
            return FileResponse(archive, as_attachment=True, filename=f'jianzhang-{timezone.localdate().isoformat()}.zip', content_type='application/zip')
    return render(request, 'journal/export.html')


class StaleEntry(Exception):
    pass


def save_entry(form, owner):
    stored = []
    try:
        with transaction.atomic():
            entry = form.save(commit=False)
            entry.owner = owner
            if entry.pk:
                revision = form.cleaned_data.get('revision') or entry.updated_at
                updated = Entry.objects.filter(pk=entry.pk, owner=owner, deleted_at__isnull=True, updated_at=revision).update(title=entry.title, body=entry.body, entry_date=entry.entry_date, mood=entry.mood, updated_at=timezone.now())
                if not updated:
                    raise StaleEntry
            else:
                entry.save()
            for content, width, height in form.cleaned_data['photos']:
                photo = Photo(entry=entry, width=width, height=height)
                photo.image.save('photo.jpg', content, save=False)
                stored.append(photo.image)
                photo.save()
            return entry
    except Exception:
        for image in stored:
            image.storage.delete(image.name)
        raise
