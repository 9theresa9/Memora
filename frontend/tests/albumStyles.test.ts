import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import postcss from 'postcss';
const css=['album.css','productionAlbum.css','editorial.css'].map(name=>readFileSync(new URL(`../src/album/${name}`,import.meta.url),'utf8')).join('\n');
function declarations(selectors:string[]){const values:Record<string,string>={};postcss.parse(css).walkRules(rule=>{if(rule.parent?.type!=='root')return;if(rule.selectors.some(s=>selectors.includes(s)))rule.walkDecls(d=>{values[d.prop]=d.value;});});return values;}
function contrast(foreground:string,background:string){const luminance=(color:string)=>{const rgb=color.replace('#','').match(/../g)!.map(x=>parseInt(x,16)/255).map(x=>x<=.04045?x/12.92:((x+.055)/1.055)**2.4);return rgb[0]*.2126+rgb[1]*.7152+rgb[2]*.0722;};const a=luminance(foreground),b=luminance(background);return (Math.max(a,b)+.05)/(Math.min(a,b)+.05);}
test('chapter detail does not clamp the only complete chapter summary',()=>{const style=declarations(['.album-chapter-cover .j-lead']);assert.notEqual(style.overflow,'hidden');assert.notEqual(style['-webkit-line-clamp'],'4');});
test('small album metadata remains readable on its lightest and darkest page surfaces',()=>{for(const selector of ['.album-grid-stage','.album-app .j-reading-label','.album-app .j-reflection-list time']){const color=declarations([selector,'.album-app '+selector]).color;assert.ok(color,selector);for(const background of ['#ffffff','#edf5fa'])assert.ok(contrast(color,background)>=4.5,`${selector} ${color} on ${background} must reach 4.5:1`);}});
test('album keyboard links receive an inset focus ring that the clipped paper edge cannot hide',()=>{const style=declarations(['.album-grid-reading:focus-visible']);assert.ok(style.outline);assert.match(style['outline-offset']||'',/^-/);});
for(const selector of ['.album-story-date span','.archive-home-reflection>span','.archive-home-reflection a'])test(`home metadata ${selector} reaches 4.5:1 on paper and pale-blue surfaces`,()=>{const raw=declarations([selector,`.album-app ${selector}`]).color;
const color=raw?.startsWith('var(')?declarations(['.editorial-app'])[raw.slice(4,-1)]:raw;assert.ok(color,selector);for(const background of ['#ffffff','#edf5fa'])assert.ok(contrast(color,background)>=4.5,`${selector} ${color} on ${background} must reach 4.5:1`);});
