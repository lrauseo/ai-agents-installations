## Memória técnica dos projetos

Para tarefas não triviais em projetos conhecidos:

- Quando o MCP agent_context_read estiver disponível, consulte o contexto
  relevante no início da tarefa, usando o identificador do projeto e a revisão
  correspondente ao workspace. Prefira uma consulta agregada.
- Trate a memória como referência e confira informações importantes no código,
  nos logs e nos testes atuais.
- Ao identificar uma decisão técnica, solução validada, problema conhecido,
  dependência ou evidência relevante para uso futuro, use agent_context_write
  para registrar um resumo objetivo com projeto, revisão, fonte e data.
- Esta instrução autoriza gravações rotineiras dessa memória técnica nos
  projetos permitidos, sem precisar solicitar autorização novamente.
- Não salve segredos, dados pessoais, logs brutos, conversas completas ou
  informações corporativas cujo compartilhamento não esteja autorizado.
- Se os MCPs estiverem indisponíveis, continue usando as fontes locais e informe
  que a consulta ou atualização da memória não foi realizada.
- Não afirme que salvou uma memória sem confirmação da ferramenta.
