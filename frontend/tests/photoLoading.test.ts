import { readFileSync } from 'node:fs';
import test from 'node:test';
import assert from 'node:assert/strict';
const source=(file:string)=>readFileSync(new URL('../src/'+file,import.meta.url),'utf8');
test('album and fragment list request only low-priority lazy thumbnails',()=>{
  for(const file of ['album/AlbumCollection.vue','memory/FragmentInbox.vue']){
    const img=source(file).match(/<img\b[^>]*>/)?.[0];
    assert.ok(img?.includes('loading="lazy"'));
    assert.ok(img?.includes('fetchpriority="low"'));
    assert.ok(img?.includes('decoding="async"'));
  }
  assert.ok(source('album/AlbumCollection.vue').includes('?thumbnail=true'));
  assert.ok(source('memory/FragmentInbox.vue').includes('photoUrl(photo.id,true)'));
});
test('detail gallery prioritizes first displayed image while deferring the rest',()=>{
  for(const file of ['production/PhotoGallery.vue','demo/components/PhotoGallery.vue']){
    const img=source(file).match(/<img\b[^>]*>/)?.[0];
    assert.ok(img?.includes(`:loading="index===0?'eager':'lazy'"`));
    assert.ok(img?.includes(`:fetchpriority="index===0?'auto':'low'"`));
    assert.ok(img?.includes('decoding="async"'));
  }
  assert.ok(source('production/PhotoGallery.vue').includes('?thumbnail=true'));
});
