package app.suprnova.fakeprovider

import java.net.InetAddress

/**
 * Runs the fake provider until it is stopped with Ctrl+C. Each argument is `name=value`, such as
 * `port=8899`, or a group for the control, such as `fault=511&on=stream`. See the README.
 */
fun main(args: Array<String>) {
    val groups = args.map { arg -> arg.split("&").associate { it.substringBefore("=") to it.substringAfter("=", "") } }
    val options = groups.fold(emptyMap<String, String>()) { all, group -> all + group.filterKeys { it in START } }
    val provider = FakeProvider(
        port = options["port"]?.toInt() ?: 8899,
        bind = InetAddress.getByName("0.0.0.0"),
        otherHost = options["otherHost"] ?: FakeProvider.homeNetworkAddress(),
    )
    groups.map { group -> group.filterKeys { it !in START } }.filter { it.isNotEmpty() }.forEach(provider::apply)
    println("The fake provider runs.")
    println("  In the Android emulator, server address: http://10.0.2.2:${provider.port}")
    println("  On this computer:                        ${provider.address}")
    println("  Username: ${FakeProvider.USER}   Password: ${FakeProvider.PASSWORD}")
    println("  Change it while it runs: ${provider.address}/fake?fault=511&on=stream   Undo: ${provider.address}/fake?reset")
    Thread.currentThread().join()
}

private val START = setOf("port", "otherHost")
