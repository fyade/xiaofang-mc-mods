package com.xiaofang404.danmakuportal;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.group.ChannelGroup;
import io.netty.channel.group.DefaultChannelGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.http.*;
import io.netty.handler.timeout.ReadTimeoutHandler;
import io.netty.util.concurrent.GlobalEventExecutor;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.concurrent.TimeUnit;

import static io.netty.handler.codec.http.HttpHeaderNames.*;
import static io.netty.handler.codec.http.HttpResponseStatus.*;

final class Webhook implements AutoCloseable {
    private static final int CAPACITY = 256;
    private final ArrayDeque<Danmaku> queue = new ArrayDeque<>();
    private final NioEventLoopGroup loops = new NioEventLoopGroup(2,
            Thread.ofPlatform().daemon().name("danmaku-http-", 0).factory());
    private volatile ChannelGroup connections;
    private boolean inWorld;
    private int active;
    private long window;
    private int requests;
    private LocalDate day = LocalDate.now();
    private int received;

    boolean running() {
        return connections != null;
    }

    // 重绑前先关闭旧连接，令牌轮换也会让旧连接失效。
    void apply(Config config) throws IOException {
        stopListener();
        if (!config.enabled()) return;
        ChannelGroup group = new DefaultChannelGroup(GlobalEventExecutor.INSTANCE, true);
        var bind = new ServerBootstrap().group(loops).channel(NioServerSocketChannel.class)
                .childHandler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel channel) {
                        group.add(channel);
                        channel.pipeline().addLast(new ReadTimeoutHandler(5), new HttpServerCodec(),
                                new HttpObjectAggregator(16384), new Handler(config, group));
                    }
                }).bind(config.localOnly() ? "127.0.0.1" : "0.0.0.0", config.port()).awaitUninterruptibly();
        if (!bind.isSuccess()) {
            group.close();
            throw new IOException("无法监听端口 " + config.port(), bind.cause());
        }
        group.add(bind.channel());
        connections = group;
    }

    void stopListener() {
        ChannelGroup old = connections;
        connections = null;
        if (old != null) old.close().awaitUninterruptibly();
        synchronized (this) {
            queue.clear();
            requests = 0;
        }
    }

    @Override
    public void close() {
        stopListener();
        loops.shutdownGracefully(0, 2, TimeUnit.SECONDS);
    }

    synchronized void worldChanged(boolean ready) {
        queue.clear();
        inWorld = ready;
        active = 0;
    }

    synchronized void active(int count) {
        active = count;
    }

    synchronized Danmaku poll() {
        return queue.poll();
    }

    synchronized int today() {
        LocalDate now = LocalDate.now();
        if (!day.equals(now)) {
            day = now;
            received = 0;
        }
        return received;
    }

    private synchronized String status() {
        return "{\"success\":true,\"inWorld\":" + inWorld + ",\"active\":" + active
                + ",\"queued\":" + queue.size() + ",\"receivedToday\":" + today() + "}";
    }

    private synchronized HttpResponseStatus enqueue(Danmaku message, ChannelGroup source) {
        if (!inWorld || source != connections) return SERVICE_UNAVAILABLE;
        long now = System.nanoTime();
        if (window == 0 || now - window >= 1_000_000_000L) {
            window = now;
            requests = 0;
        }
        if (requests >= 100 || queue.size() >= CAPACITY) return TOO_MANY_REQUESTS;
        requests++;
        queue.add(message);
        today();
        received++;
        return OK;
    }

    private final class Handler extends SimpleChannelInboundHandler<FullHttpRequest> {
        private final Config config;
        private final ChannelGroup source;
        private boolean handled;

        Handler(Config config, ChannelGroup source) {
            this.config = config;
            this.source = source;
        }

        @Override
        protected void channelRead0(ChannelHandlerContext ctx, FullHttpRequest request) {
            if (handled) return;
            handled = true;
            if (!request.decoderResult().isSuccess()) {
                error(ctx, BAD_REQUEST, "无效 HTTP 请求");
                return;
            }
            if (request.headers().contains(ORIGIN)) {
                error(ctx, FORBIDDEN, "不接受浏览器跨域调用");
                return;
            }
            String auth = request.headers().get(AUTHORIZATION, "");
            if (config.requireToken() && !MessageDigest.isEqual(
                    ("Bearer " + config.token()).getBytes(StandardCharsets.UTF_8), auth.getBytes(StandardCharsets.UTF_8))) {
                error(ctx, UNAUTHORIZED, "令牌无效");
                return;
            }
            if (request.uri().equals("/api/status")) {
                if (request.method().equals(HttpMethod.GET)) respond(ctx, OK, status());
                else error(ctx, METHOD_NOT_ALLOWED, "请使用 GET");
                return;
            }
            if (!request.uri().equals("/api/danmaku")) {
                error(ctx, NOT_FOUND, "未知接口");
                return;
            }
            if (!request.method().equals(HttpMethod.POST)) {
                error(ctx, METHOD_NOT_ALLOWED, "请使用 POST");
                return;
            }
            String type = request.headers().get(CONTENT_TYPE, "").split(";", 2)[0].strip();
            if (!"application/json".equalsIgnoreCase(type)) {
                error(ctx, UNSUPPORTED_MEDIA_TYPE, "请使用 application/json");
                return;
            }
            Danmaku message;
            try {
                var json = StandardCharsets.UTF_8.newDecoder().decode(request.content().nioBuffer());
                message = Danmaku.parse(json.toString());
            } catch (IOException | IllegalStateException | IllegalArgumentException e) {
                error(ctx, BAD_REQUEST, "请检查 userId、nickname、content 和 avatar 字段");
                return;
            }
            HttpResponseStatus result = enqueue(message, source);
            if (result == OK) respond(ctx, OK, "{\"success\":true,\"message\":\"弹幕已接收\"}");
            else error(ctx, result, result == SERVICE_UNAVAILABLE ? "未进入世界" : "弹幕过多，请稍后重试");
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
            ctx.close();
        }
    }

    private static void error(ChannelHandlerContext ctx, HttpResponseStatus status, String message) {
        respond(ctx, status, "{\"success\":false,\"message\":\"" + message + "\"}");
    }

    private static void respond(ChannelHandlerContext ctx, HttpResponseStatus status, String body) {
        var response = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, status,
                Unpooled.copiedBuffer(body, StandardCharsets.UTF_8));
        response.headers().set(CONTENT_TYPE, "application/json; charset=utf-8")
                .setInt(CONTENT_LENGTH, response.content().readableBytes()).set(CONNECTION, "close");
        ctx.writeAndFlush(response).addListener(io.netty.channel.ChannelFutureListener.CLOSE);
    }
}
