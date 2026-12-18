# Keycloak na entrada do MCP do n8n

Cliente MCP → gateway → MCP Server Trigger v2 → subworkflow → Quarkus.

O gateway verifica JWTs Keycloak ou o Bearer atual a cada requisição Streamable HTTP. Encaminha somente a credencial estática do Trigger correspondente. O n8n não recebe a identidade do usuário. A configuração de OAuth2 no Quarkus é independente.

## 1. Preparar os Triggers

Mantenha Bearer Auth nos workflows publicados. Confirme os caminhos de produção /mcp/agent-context-read e /mcp/agent-context-write. O gateway aceita somente esses caminhos. Use as credenciais Agent Context MCP read e Agent Context MCP write, distintas e aleatórias. Não use CONTEXT_READ_TOKEN ou CONTEXT_WRITE_TOKEN.

## 2. Configurar o realm

- Para login interativo, registre o aplicativo que vai consumir o MCP como cliente OpenID Connect. Em clientes públicos use Client authentication OFF, Standard flow ON, PKCE S256 obrigatório e Direct access grants OFF. Cadastre exatamente a redirect URI fornecida pelo aplicativo. Para clientes confidenciais use a autenticação exigida pelo aplicativo. Preserve o client n8n-mcp de automação.
- Nos client scopes do aplicativo, inclua um mapper Audience com Included Custom Audience igual à URL pública completa de leitura, por exemplo `https://mcp.example.com/mcp/agent-context-read`. Habilite Add to access token. Para escrita use outro cliente ou escopo restrito com a URL terminada em agent-context-write. A audiência interna mcp-server sozinha não serve na entrada.
- Atribua ao usuário ou grupo a client role mcp-read ou mcp-write de mcp-server. Confira os escopos efetivos e a presença de resource_access.mcp-server.roles, typ Bearer, sub, exp, iss e aud no access token RS256. Para automação atribua a role à service account do cliente externo.
- O aplicativo precisa aceitar o Client ID pré-registrado ou ter um mecanismo de registro compatível com seu Keycloak. O gateway anuncia o realm via RFC 9728. Não fornece registro dinâmico de clientes. Verifique no cliente o suporte a discovery OIDC e no realm o parâmetro resource usado pelo cliente. Se necessário, configure manualmente os endpoints do realm /protocol/openid-connect/auth e /protocol/openid-connect/token.

## 3. Subir e publicar

Em integrations/n8n, copie apenas as variáveis MCP_PUBLIC_ORIGIN, MCP_N8N_ORIGIN, MCP_ISSUER, MCP_TRIGGER_READ e MCP_TRIGGER_WRITE de .env.example para .env. Use origens sem barra final e o issuer exato do realm. Deixe a escrita vazia para começar só com leitura. Proteja o arquivo com chmod 600. O nome n8n deve resolver na rede N8N_NETWORK.

```sh
docker compose -f docker-compose.yml -f docker-compose.gateway.yml up -d --build mcp-gateway
```

Publique um host HTTPS dedicado para o gateway. Exemplo de bloco dentro do server TLS do Nginx no host, preservando caminho, Authorization, WWW-Authenticate e streaming.

```nginx
location / {
    proxy_pass http://127.0.0.1:8181;
    proxy_http_version 1.1;
    proxy_buffering off;
    proxy_read_timeout 3600s;
}
```

Para um proxy em container na mesma rede, use http://mcp-gateway:8080. Para manter as URLs antigas, encaminhe apenas os dois caminhos MCP e os respectivos caminhos de metadados ao gateway no proxy existente. Restrinja acesso direto aos Triggers na origem após migrar os clientes. Enquanto o Bearer estiver habilitado, quem possuir esse segredo continua podendo entrar sem login. O gateway aceita clientes sem Origin ou com Origin igual à origem pública.

## 4. Validar

```sh
curl -i https://mcp.example.com/mcp/agent-context-read
curl -i https://mcp.example.com/.well-known/oauth-protected-resource/mcp/agent-context-read
```

Espere 401 com WWW-Authenticate e depois 200 com resource e authorization_servers. Em um cliente MCP compatível, selecione Streamable HTTP e OAuth2 na primeira URL. Conclua o login no Keycloak e execute tools/list. Repita com Bearer. JWT inválido resulta em 401 e role ausente em 403. Confira se a escrita sem permissão é recusada. O gateway não encerra streams em andamento ao expirar o JWT.

Para testes locais com Node 24, rode npm ci e npm test nesta pasta. Para reverter, restaure o roteamento original do proxy antes de parar o gateway.
