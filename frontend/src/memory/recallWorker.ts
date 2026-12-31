import {parseNotes} from './recall';
self.onmessage=({data})=>{
 try{self.postMessage({rows:parseNotes(data.text,data.source,data.limit)});}
 catch{self.postMessage({error:true});}
};
