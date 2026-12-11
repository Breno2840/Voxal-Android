# Voxal-Android

Cliente Android nativo do [Voxal](https://github.com/ErwannRobin/Voxal), desenvolvido em Kotlin e Jetpack Compose.

## Objetivo

Criar uma implementação Android nativa, sem navegador, WebView ou camada Capacitor, mantendo interoperabilidade com as salas e os participantes do Voxal original.

## Base técnica

- Kotlin + Jetpack Compose + Material 3
- Android nativo (sem Flutter, Java de aplicação ou layouts XML)
- WebRTC nativo para áudio P2P
- Cliente de sinalização compatível com PeerJS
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

A base Kotlin/Compose e o primeiro codec JSON do protocolo de sala estão implementados, com testes unitários para o handshake `hello`, heartbeat, estado de participantes e tolerância a campos desconhecidos.

**Ainda não há transporte PeerJS/WebSocket nem chamadas WebRTC interoperáveis.** Essa será a próxima etapa; a implementação só será considerada compatível após testes reais com o Voxal original.

## Desenvolvimento

Abra o projeto no Android Studio. O workflow do GitHub Actions executa `:app:assembleDebug` a cada push na branch `main`.

A licença de distribuição do cliente será definida antes da publicação. Consulte as licenças e atribuições de todas as dependências utilizadas.


## PeerJS signaling transport

The first native broker layer follows the original Voxal-bundled PeerJS **1.5.4** conventions: PeerServer ID allocation (`/peerjs/peerjs/id`), the `/peerjs` WebSocket endpoint, `OPEN` broker notification, JSON signaling frames and the five-second broker heartbeat. The transport is separate from the Voxal room-message codec.

This is not yet a complete PeerJS client: DataConnection SDP negotiation, ICE candidate routing, remote peer lifecycle and the WebRTC audio mesh remain to be implemented and tested against the original app. A successful WebSocket connection alone does not establish room interoperability.
