import {defineAsyncComponent} from 'vue';
export const RecallDesk=defineAsyncComponent(()=>import('./memory/RecallDesk.vue'));
export const TopicEditor=defineAsyncComponent(()=>import('./memory/TopicEditor.vue'));
export const FragmentInbox=defineAsyncComponent(()=>import('./memory/FragmentInbox.vue'));
export const ReflectionComparison=defineAsyncComponent(()=>import('./memory/ReflectionComparison.vue'));
export const SafetySettings=defineAsyncComponent(()=>import('./production/SafetySettings.vue'));
export const EditorForm=defineAsyncComponent(()=>import('./production/EditorForm.vue'));
export const PhotoGallery=defineAsyncComponent(()=>import('./production/PhotoGallery.vue'));
export const MemoryAtlas=defineAsyncComponent(()=>import('./memory/MemoryAtlas.vue'));
