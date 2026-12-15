export default { async fetch(request, env) {
 const url = new URL(request.url);
 const headers = {'Cache-Control':'no-store','X-Content-Type-Options':'nosniff'};
 if (url.pathname !== '/health' || request.method !== 'GET') return new Response('Not found',{status:404,headers});
 try {
   const schema = await env.DB.prepare('SELECT version FROM schema_version ORDER BY version DESC LIMIT 1').first();
   if (!schema) throw new Error('missing schema');
   return Response.json({service:'teledrive-cloud-sharing',database:'ready',schema: schema.version,mtproto:'not-configured',sharing:'disabled'},{headers});
 } catch { return Response.json({service:'teledrive-cloud-sharing',database:'unavailable',sharing:'disabled'},{status:503,headers}); }
} };
