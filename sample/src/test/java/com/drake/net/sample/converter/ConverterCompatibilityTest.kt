package com.drake.net.sample.converter

import android.app.Application
import com.drake.net.exception.ConvertException
import com.drake.net.exception.RequestParamsException
import com.drake.net.exception.ServerResponseException
import com.drake.net.request.kType
import com.drake.net.sample.model.GameModel
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.protobuf.ProtoBuf
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.reflect.typeOf

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
class ConverterCompatibilityTest {
    private val model = GameModel(total = 1, list = listOf(GameModel.Data(id = 17, name = "Demo")))

    private fun response(bytes: ByteArray, code: Int = 200, withType: Boolean = true): Response {
        val request = Request.Builder().url("https://example.test/games").apply {
            if (withType) kType = typeOf<GameModel>()
        }.build()
        return Response.Builder().request(request).code(code).message("fixture")
            .protocol(Protocol.HTTP_1_1).body(bytes.toResponseBody()).build()
    }

    @Test fun fastJsonReadsNestedModelsAndKeepsKotlinDefaults() {
        val json = """{"total":1,"list":[{"id":17,"name":"Demo"}]}"""
        for (payload in listOf(json, """{"errorCode":0,"data":$json}""")) {
            response(payload.toByteArray()).use {
                assertEquals(model, FastJsonConverter().onConvert<GameModel>(GameModel::class.java, it))
            }
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test fun protobufDecodesUsingRequestTypeAndRejectsMissingType() {
        val bytes = ProtoBuf.encodeToByteArray(GameModel.serializer(), model)
        response(bytes).use {
            assertEquals(model, ProtobufConverter().onConvert<GameModel>(GameModel::class.java, it))
        }
        response(bytes, withType = false).use {
            assertThrows(ConvertException::class.java) {
                ProtobufConverter().onConvert<GameModel>(GameModel::class.java, it)
            }
        }
    }

    @Test fun invalidHttpStatusDoesNotParseTheResponseAsSuccess() {
        for (converter in listOf(FastJsonConverter(), ProtobufConverter())) {
            response("plain".toByteArray(), withType = false).use {
                assertEquals("plain", converter.onConvert<String>(String::class.java, it))
            }
            response(byteArrayOf(), 302).use {
                assertThrows(ConvertException::class.java) {
                    converter.onConvert<GameModel>(GameModel::class.java, it)
                }
            }
            response(byteArrayOf(), 400).use {
                assertThrows(RequestParamsException::class.java) {
                    converter.onConvert<GameModel>(GameModel::class.java, it)
                }
            }
            response(byteArrayOf(), 503).use {
                assertThrows(ServerResponseException::class.java) {
                    converter.onConvert<GameModel>(GameModel::class.java, it)
                }
            }
        }
    }
}
