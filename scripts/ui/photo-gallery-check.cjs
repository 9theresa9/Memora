/** Runs inside synthetic album-smoke.cjs context; never contacts a private archive. */
const assert=require('node:assert/strict');
async function checkPhotoGallery(page,ready){
 const trigger=page.locator('.photo-preview-trigger').first();
 const viewer=page.locator('.photo-viewer');
 const startingUrl=page.url(),startingTabs=page.context().pages().length;
 // Both fixture photos must exist for directional navigation.
 assert.ok(await page.locator('.photo-preview-trigger').count()>=2,'Use at least two photos in the synthetic detail fixture');
 await trigger.scrollIntoViewIfNeeded();
 await trigger.click();
 await viewer.waitFor({state:'visible'});
 assert.equal(await page.url(),startingUrl);
 assert.equal(page.context().pages().length,startingTabs);
 assert.equal(await viewer.evaluate(el=>el.open&&el.matches(':modal')),true);
 assert.match(await viewer.getByText('1 / 2',{exact:true}).textContent(),/^1 \/ 2$/);
 assert.equal(await viewer.getByRole('button',{name:'上一张照片'}).isDisabled(),true);
 await page.waitForFunction(()=>document.querySelector('.photo-viewer-stage img')?.naturalWidth>0);
 await viewer.getByRole('button',{name:'下一张照片'}).click();
 assert.equal(await viewer.getByText('2 / 2',{exact:true}).count(),1);
 assert.equal(await viewer.getByRole('button',{name:'下一张照片'}).isDisabled(),true);
 assert.equal(await viewer.getByRole('button',{name:'下一张照片'}).evaluate(el=>document.activeElement===el),true,'The reached boundary must not remove keyboard focus');
 await page.keyboard.press('ArrowLeft');
 assert.equal(await viewer.getByText('1 / 2',{exact:true}).count(),1);
 await page.keyboard.press('ArrowRight');
 assert.equal(await viewer.getByText('2 / 2',{exact:true}).count(),1);
 await page.keyboard.press('Escape');
 await viewer.waitFor({state:'hidden'});
 assert.equal(await trigger.evaluate(el=>document.activeElement===el),true);
 assert.equal(await page.locator('.photo-viewer-stage img').count(),0);
 // The privacy-lock path must tear down the top layer and remove photo sources.
 await trigger.click();await viewer.waitFor({state:'visible'});
 await page.evaluate(()=>window.dispatchEvent(new Event('blur')));
 await viewer.waitFor({state:'hidden'});
 assert.equal(await page.locator('.photo-viewer[open]').count(),0);
 assert.equal(await page.locator('.photo-viewer-stage img').count(),0);
 await page.evaluate(()=>window.dispatchEvent(new Event('focus')));
 await ready();
 assert.equal(await page.locator('.photo-viewer[open]').count(),0);
 assert.equal(page.url(),startingUrl);
 // Responsive viewer: the same synthetic fixture, no horizontal clipping.
 const original=page.viewportSize();
 try{
  await page.setViewportSize({width:390,height:844});
  await page.locator('.photo-preview-trigger').first().click();
  await viewer.waitFor({state:'visible'});
  assert.ok(await viewer.evaluate(el=>{const r=el.getBoundingClientRect();return r.left>=-1&&r.right<=innerWidth+1&&r.top>=-1&&r.bottom<=innerHeight+1;}));
  await viewer.getByRole('button',{name:'关闭照片查看器'}).click();
  await viewer.waitFor({state:'hidden'});
 } finally {if(original)await page.setViewportSize(original);}
}
module.exports={checkPhotoGallery};
