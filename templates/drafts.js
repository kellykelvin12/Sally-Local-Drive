const form=document.querySelector('#draft')
if(form) {
 const field=form.querySelector('textarea'), state=form.querySelector('output'), use=form.querySelector('[type=button]')
 let version=-1, pending=false, changed=false, conflict=false, latest
 field.readOnly=true
 field.oninput=()=>{ changed=true }
 use.onclick=()=>{ if(latest){ field.value=latest.body; version=latest.version; changed=conflict=false;use.hidden=true } }
 const poll=async()=>{
   if(pending||conflict||document.hidden)return
   pending=true
   try{
     const sent=field.value
     const update=changed&&version>=0
     const res=await fetch(form.dataset.url,update?{method:'POST',headers:{'X-Sally-Nonce':form.elements.nonce.value,'Content-Type':'application/json'},body:JSON.stringify({body:sent,version})}:{})
     if(!res.ok)throw Error()
     const data=await res.json()
     if(data.conflict||(update&&field.value!==sent&&data.body!==sent)||(!update&&changed&&version!==data.version)){
       conflict=true;latest=data;use.hidden=false
       state.value='Another person edited this draft. Save your version or load theirs.'
       return
     }
     if(field.value===sent && (!changed||update)){
       if(field.value!==data.body)field.value=data.body
       changed=false
     }
     version=data.version;field.readOnly=false
     state.value='Shared draft '+version+(data.author?' · '+data.author:'')
   }catch(e){state.value='Waiting for connection…'}finally{pending=false}
 }
 poll()
 setInterval(poll,2200)
}
