# Voxal-Android

Cliente Android nativo do [Voxal](https://github.com/ErwannRobin/Voxal), desenvolvido em Kotlin e Jetpack Compose.

## Objetivo

Criar uma implementação Android nativa, sem navegador, WebView ou camada Capacitor, mantendo interoperabilidade com as salas e os participantes do Voxal original.

## Base técnica

- Kotlin + Jetpack Compose + Material 3
- Android nativo (sem Flutter, Java de aplicação ou layouts XML)
- WebRTC nativo para áudio P2P
- Cliente de sinalização compatível com PeerJS 1.5.4
- Protocolo de sala compatível com Voxal protocol v5
- Identificador: `com.breno2840.voxal`

## Protocolo e topologia

- Sinalização em estrela: anfitrião ↔ participantes por PeerJS DataConnection.
- Áudio em malha completa: participante ↔ participante por WebRTC MediaConnection.
- Áudio não é encaminhado por SFU.
- Migração do anfitrião segue a cadeia autoritativa `successorIds` / `deputyId`.
- Heartbeat do anfitrião: 2 segundos; timeout: 7 segundos.
- Mensagens desconhecidas e campos futuros devem ser tolerados.

Referências:
- [Código-fonte original](https://github.com/ErwannRobin/Voxal)
- [Arquitetura e protocolo](https://github.com/ErwannRobin/Voxal/blob/main/src/main.js)
- [Migração de anfitrião](https://github.com/ErwannRobin/Voxal/blob/main/docs/host-migration.md)

## Estado atual

A base Kotlin/Compose, o codec JSON do protocolo de sala e a conexão ao broker PeerJS estão implementados. A camada PeerJS DataConnection cria DataChannels WebRTC confiáveis e negocia SDP/ICE. Conexões de saída anunciam `serialization: "json"`; conexões recebidas aceitam o padrão `binary` do PeerJS original por meio de um codec BinaryPack nativo para mensagens JSON, incluindo objetos, arrays, strings, números, booleanos e valores nulos. Também são tratados quadros de encerramento PeerJS e candidatos ICE que chegam antes do OFFER. A nova camada `VoxalRoomSession` coordena o início da entrada em uma sala: conecta ao host, envia `hello` após abrir o DataChannel, processa redirecionamentos, `pseudo-assigned` e `peer-list`, e mantém o heartbeat do participante a cada 2 segundos com detecção de timeout de 7 segundos.

**A interoperabilidade ainda não está concluída.** O codec cobre os tipos usados pelo protocolo de sala Voxal, mas não implementa payloads binários arbitrários nem extensões BinaryPack. Ainda falta ligar o controlador de sessão à interface, implementar a criação de salas e o tratamento completo do papel de anfitrião, validar ICE/TURN em redes reais e implementar a malha de áudio WebRTC. Os testes unitários e a compilação verificam a estrutura do protocolo, mas não substituem o teste entre dois dispositivos.

## Desenvolvimento

Abra o projeto no Android Studio. O workflow do GitHub Actions executa os testes unitários e `:app:assembleDebug` a cada push na branch `main`.

A licença de distribuição do cliente será definida antes da publicação. Consulte as licenças e atribuições de todas as dependências utilizadas.
