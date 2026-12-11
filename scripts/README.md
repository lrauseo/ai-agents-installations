# Testes econômicos

Use PowerShell 7 e o runner compartilhado `scripts/Invoke-CompactTest.ps1`, a partir do diretório do projeto. Mantenha o caminho absoluto do runner disponível para os agentes; não é necessário copiá-lo para cada projeto.

Exemplos (ajuste comandos e argumentos à configuração real):

```powershell
& C:/ai-agents-installations/scripts/Invoke-CompactTest.ps1 -Command ./mvnw.cmd -Arguments '-B','-ntp','test','-Dtest=MinhaClasseTest'
& C:/ai-agents-installations/scripts/Invoke-CompactTest.ps1 -Command npm.cmd -Arguments 'test','--','--watch=false'
& C:/ai-agents-installations/scripts/Invoke-CompactTest.ps1 -Command flutter -Arguments 'test','test/widget_test.dart'
```

Para arrays de argumentos, prefira chamar o script diretamente dentro de uma sessão PowerShell (`& caminho/do/script.ps1 -Command ... -Arguments @(...)`); a passagem de arrays via `pwsh -File` depende do shell chamador. O runner retorna o código de saída original, duração e caminho de log temporário. PASS significa apenas comando bem-sucedido; valide contagens reais nos relatórios do framework. Não passe segredos em argumentos; em execução sensível use `-FailureTail 0`, revise e higienize trechos antes de enviar ao modelo. Apague logs temporários quando não forem mais necessários.

Reviewer reutiliza evidência da mesma versão do workspace (inclusive alterações não commitadas), ambiente, comando e escopo; repete apenas quando necessário. Gates obrigatórios continuam valendo. Não há economia medida até comparar sessões equivalentes.
