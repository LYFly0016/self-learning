#!/usr/bin/env python3
"""Cloudfly 房价 Demo 的轻量并发压测脚本。

只依赖 Python 标准库，适合在 ECS 上直接运行：

    python3 scripts/load_test.py \
        --base https://127.0.0.1 \
        --requests 600 \
        --concurrency 60

脚本会：
1. 登录（不存在则注册）一个固定测试用户；
2. 可选：通过 8080/8081/8082 直接预热每个应用实例的真实房价缓存；
3. 通过 Nginx 负载均衡入口并发请求 Demo 路径；
4. 输出 RPS、状态码、p50/p95/p99 延迟和 X-Instance 分布。

学习站的 / 与 /notes/** 由独立 site 应用提供，不计入本脚本的实例分布。
注意：测试用户是 loadtest_demo，测试完成后可以按需删除。
"""

import argparse
import http.client
import json
import re
import ssl
import time
from concurrent.futures import ThreadPoolExecutor, as_completed
from urllib.parse import urlsplit

DEFAULT_PATHS = [
    "/cloud/house-price/index.html",
    "/api/house-prices/real",
    "/api/auth/me",
]


def make_connection(base, timeout):
    parts = urlsplit(base)
    host = parts.hostname or "127.0.0.1"

    if parts.scheme == "http":
        return http.client.HTTPConnection(
            host, parts.port or 80, timeout=timeout)

    context = ssl._create_unverified_context()
    return http.client.HTTPSConnection(
        host, parts.port or 443, timeout=timeout, context=context)


def request(base, method, path, body=None, headers=None, timeout=20):
    connection = make_connection(base, timeout)
    request_headers = {
        "Accept": "application/json",
        "User-Agent": "cloudfly-load-test/1.0",
    }

    if headers:
        request_headers.update(headers)

    payload = None

    if body is not None:
        request_headers["Content-Type"] = "application/json"
        payload = json.dumps(body).encode("utf-8")

    try:
        connection.request(method, path, body=payload,
                           headers=request_headers)
        response = connection.getresponse()
        data = response.read()
        return response.status, response.headers, data
    finally:
        connection.close()


def login_or_register(args):
    credentials = {
        "username": args.user,
        "password": args.password,
    }

    status, headers, body = request(
        args.base, "POST", "/api/auth/login", credentials)

    if status != 200:
        status, _, body = request(
            args.base, "POST", "/api/auth/register", credentials)

        if status not in (200, 201, 409):
            raise SystemExit(
                f"注册失败：HTTP {status} {body[:200]!r}")

        status, headers, body = request(
            args.base, "POST", "/api/auth/login", credentials)

    if status != 200:
        raise SystemExit(
            f"登录失败：HTTP {status} {body[:200]!r}")

    set_cookie = headers.get("Set-Cookie", "")
    match = re.search(r"SESSION_ID=([^;]+)", set_cookie)

    if not match:
        raise SystemExit("登录成功但没有拿到 SESSION_ID")

    print(f"session established: user={args.user}")
    return match.group(1)


def warmup_instances(args, session_id):
    if not args.warmup_ports.strip():
        return

    for raw_port in args.warmup_ports.split(","):
        raw_port = raw_port.strip()

        if not raw_port:
            continue

        port = int(raw_port)
        connection = http.client.HTTPConnection(
            "127.0.0.1", port, timeout=30)

        try:
            connection.request(
                "GET", "/api/house-prices/real",
                headers={
                    "Accept": "application/json",
                    "Cookie": f"SESSION_ID={session_id}",
                },
            )
            response = connection.getresponse()
            response.read()
            print(f"warmup instance :{port} -> HTTP {response.status}")
        except Exception as error:  # noqa: BLE001
            print(f"warmup instance :{port} failed: {error}")
        finally:
            connection.close()


def one_request(args, session_id, path):
    started = time.perf_counter()

    try:
        status, headers, _ = request(
            args.base, "GET", path,
            headers={"Cookie": f"SESSION_ID={session_id}"},
            timeout=args.timeout,
        )
        latency = time.perf_counter() - started
        instance = headers.get("X-Instance", "unknown")
        return status, latency, instance, None
    except Exception as error:  # noqa: BLE001
        latency = time.perf_counter() - started
        return 0, latency, "error", str(error)


def percentile(values, percent):
    if not values:
        return 0.0

    ordered = sorted(values)
    index = round((percent / 100.0) * (len(ordered) - 1))
    index = max(0, min(len(ordered) - 1, index))
    return ordered[index]


def main():
    parser = argparse.ArgumentParser(
        description="Cloudfly site load test")
    parser.add_argument("--base", default="https://127.0.0.1",
                        help="负载均衡入口，例如 https://127.0.0.1")
    parser.add_argument("--requests", type=int, default=600,
                        help="总请求数")
    parser.add_argument("--concurrency", type=int, default=60,
                        help="并发数")
    parser.add_argument("--user", default="loadtest_demo",
                        help="测试用户名")
    parser.add_argument("--password", default="LoadTest123!",
                        help="测试用户密码")
    parser.add_argument("--paths", default=",".join(DEFAULT_PATHS),
                        help="逗号分隔的请求路径列表")
    parser.add_argument("--warmup-ports", default="8080,8081,8082",
                        help="直接预热实例的宿主机端口；留空则跳过")
    parser.add_argument("--timeout", type=float, default=20.0,
                        help="单请求超时秒数")
    args = parser.parse_args()

    paths = [path.strip() for path in args.paths.split(",")
             if path.strip()]

    if not paths:
        raise SystemExit("至少需要一个请求路径")

    if args.requests <= 0 or args.concurrency <= 0:
        raise SystemExit("requests / concurrency 必须大于 0")

    print(
        f"load test: base={args.base} "
        f"requests={args.requests} concurrency={args.concurrency}")
    print(f"paths: {', '.join(paths)}")

    session_id = login_or_register(args)
    warmup_instances(args, session_id)

    results = []
    started = time.perf_counter()

    with ThreadPoolExecutor(max_workers=args.concurrency) as executor:
        futures = [
            executor.submit(
                one_request, args, session_id,
                paths[index % len(paths)])
            for index in range(args.requests)
        ]

        for future in as_completed(futures):
            results.append(future.result())

    duration = time.perf_counter() - started

    status_counts = {}
    instance_counts = {}
    latencies = []
    errors = []

    for status, latency, instance, error in results:
        status_counts[status] = status_counts.get(status, 0) + 1
        instance_counts[instance] = instance_counts.get(instance, 0) + 1

        if status == 0:
            errors.append(error)
        else:
            latencies.append(latency)

    success_count = len(latencies)
    rps = args.requests / duration if duration > 0 else 0.0

    print()
    print("=== result ===")
    print(f"duration      : {duration:.2f}s")
    print(f"throughput    : {rps:.2f} req/s")
    print(f"success rate  : {success_count}/{args.requests} "
          f"({success_count * 100.0 / args.requests:.1f}%)")
    print(f"status codes  : {dict(sorted(status_counts.items()))}")
    print(
        "latency (ms)  : "
        f"p50={percentile(latencies, 50) * 1000:.1f} "
        f"p95={percentile(latencies, 95) * 1000:.1f} "
        f"p99={percentile(latencies, 99) * 1000:.1f} "
        f"max={max(latencies, default=0) * 1000:.1f}")
    print(f"X-Instance    : {dict(sorted(instance_counts.items()))}")

    if errors:
        print(f"errors        : {len(errors)}")
        print(f"first error   : {errors[0][:300]}")

    print()
    print(f"test user: {args.user} (记得按需清理)")


if __name__ == "__main__":
    main()
