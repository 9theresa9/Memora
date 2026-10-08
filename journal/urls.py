from django.urls import path
from . import views
app_name = 'journal'
urlpatterns = [
    path('', views.timeline, name='timeline'),
    path('entries/new/', views.create, name='create'),
    path('entries/<int:pk>/', views.detail, name='detail'),
    path('entries/<int:pk>/edit/', views.edit, name='edit'),
    path('entries/<int:pk>/delete/', views.delete, name='delete'),
    path('entries/<int:pk>/restore/', views.restore, name='restore'),
    path('trash/', views.trash, name='trash'),
    path('photos/<int:pk>/', views.photo, name='photo'),
    path('export/', views.export, name='export'),
]
