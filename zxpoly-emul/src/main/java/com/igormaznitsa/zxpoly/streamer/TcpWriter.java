package com.igormaznitsa.zxpoly.streamer;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.util.concurrent.TimeUnit;

public class TcpWriter extends AbstractTcpSingleThreadServer {

  public TcpWriter(
      final String id,
      final int bufferSize,
      final InetAddress address,
      final int port
  ) {
    super(id, bufferSize, address, port);
  }

  public void write(final byte[] data) {
    this.buffer.offer(data);
  }

  @Override
  protected void doBusiness(Socket socket) throws Exception {
    final OutputStream outStream = socket.getOutputStream();
    while (!this.isStopped() && !Thread.currentThread().isInterrupted()) {
      final byte[] next = this.buffer.poll(100L, TimeUnit.MILLISECONDS);
      if (next != null) {
        outStream.write(next);
      }
    }
  }
}
