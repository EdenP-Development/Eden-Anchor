// Shared exact HTTPS origin validation for private transport.
export function privateOrigin(value){
  try {const u=new URL(value);return u.protocol==="https:"&&u.origin===value&&u.port===""&&u.username===""&&u.password===""?u.origin:null}
  catch{return null}
}
