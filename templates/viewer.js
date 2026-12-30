document.addEventListener('keydown', e => {
  if(e.defaultPrevented || e.altKey || e.ctrlKey || e.metaKey || e.target.closest('input,textarea,select,video,audio,[contenteditable]'))return
  const direction={ArrowLeft:'prev',ArrowRight:'next'}[e.key]
  if(direction)document.querySelector('a[rel="'+direction+'"]')?.click()
})
for(const form of document.querySelectorAll('form[enctype="multipart/form-data"]')){
  form.addEventListener('submit',e=>{
    const btn=e.submitter
    if(!btn)return
    e.preventDefault()
    const data=new FormData(form)
    data.set(btn.name,btn.value)
    btn.disabled=true
    const status=document.createElement('output'), bar=document.createElement('progress')
    bar.max=100
    form.querySelectorAll('output,progress').forEach(x=>x.remove())
    form.append(bar,status)
    const upload=new XMLHttpRequest(), start=performance.now()
    upload.open('POST',form.getAttribute('action') || location.href)
    upload.upload.onprogress=ev=>{
      if(!ev.lengthComputable || !ev.loaded)return
      bar.value=100*ev.loaded/ev.total
      const left=Math.ceil((performance.now()-start)*(ev.total/ev.loaded-1)/1000)
      status.textContent=ev.loaded===ev.total?' Saving on PC…':' '+Math.floor(bar.value)+'% · about '+left+' s left'
    }
    upload.onloadend=()=>{
      btn.disabled=false
      if(upload.status===200) {
        const html=new DOMParser().parseFromString(upload.responseText,'text/html')
        const message=html.querySelector('.message')
        if(message){status.textContent=' '+message.textContent;bar.remove()}
        else location.assign(upload.responseURL)
      } else status.textContent=' Upload failed. Check the connection and file size.'
    }
    upload.send(data)
  })
}
for(const bar of document.querySelectorAll('.batchbar')){
 const form=bar.closest('form'), boxes=Array.from(form.elements).filter(e=>e.type==='checkbox'&&e.name==='key')
 let last
 function refresh(){
   const n=boxes.filter(e=>e.checked).length
   bar.querySelector('.total').textContent=n+' selected'
   bar.querySelector('.choose').textContent=n===boxes.length?'Clear selection':'Select page'
   bar.querySelector('.ops').hidden=!n
 }
 bar.querySelector('.choose').onclick=()=>{
   const all=boxes.every(e=>e.checked)
   boxes.forEach(e=>e.checked=!all)
   refresh()
 }
 boxes.forEach((e,i)=>e.addEventListener('click',ev=>{
   if(ev.shiftKey && last!==undefined)boxes.slice(Math.min(last,i),Math.max(last,i)+1).forEach(x=>x.checked=e.checked)
   last=i
   refresh()
 }))
 form.addEventListener('submit',e=>{
    if(e.submitter?.value==='trash'&&!confirm('Move '+boxes.filter(x=>x.checked).length+' PC copies to Trash? Phone originals will stay on the phone.'))e.preventDefault()
 })
 window.addEventListener('pageshow',refresh)
 refresh()
}
