package com.recodex.studio.core.proto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ProtoEngineTest {
    private val schemaText = """
        syntax = "proto3";
        package tutorial;
        option java_package = "com.example.tutorial";
        option java_multiple_files = true;
        option java_outer_classname = "AddressBookProto";

        message Person {
          string name = 1;
          int32 id = 2;
          optional string nickname = 3;
          enum PhoneType { MOBILE = 0; HOME = 1; WORK = 2; }
          message PhoneNumber {
            string number = 1;
            PhoneType type = 2;
          }
          repeated PhoneNumber phones = 4;
          map<string, string> labels = 5;
          oneof contact {
            string sms = 6;
            string url = 7;
          }
        }
        enum Status { UNKNOWN = 0; ACTIVE = 1; }
        message Empty {}
        service AddressBookService {
          rpc GetPerson (Person) returns (Person);
          rpc StreamPeople (stream Person) returns (stream Person) { option deprecated = true; }
        }
    """.trimIndent()

    private fun schema() = ProtoParserFacade.parse(schemaText, "addressbook.proto")

    @Test
    fun parsesMessagesFieldsEnumsAndServices() {
        val s = schema()
        assertEquals("proto3", s.syntax)
        assertEquals("tutorial", s.packageName)
        assertEquals("com.example.tutorial", s.javaPackage)
        assertEquals("AddressBookProto", s.javaOuterClassname)
        assertTrue(s.javaMultipleFiles)
        assertEquals(3, s.totalMessageCount) // Person, PhoneNumber, Empty
        assertEquals(2, s.totalEnumCount) // Status, Person.PhoneType
        assertEquals(1, s.services.size)
        val person = s.messages.first { it.name == "Person" }
        assertEquals(listOf("name", "id", "nickname", "phones", "labels", "sms", "url"), person.fields.map { it.name })
        assertEquals(FieldLabel.OPTIONAL, person.fields.first { it.name == "nickname" }.label)
        assertEquals(FieldLabel.REPEATED, person.fields.first { it.name == "phones" }.label)
        assertTrue(person.fields.first { it.name == "labels" }.type.isMap)
        assertEquals("string", person.fields.first { it.name == "labels" }.type.mapKey)
        assertEquals("string", person.fields.first { it.name == "labels" }.type.mapValue)
        assertEquals("contact", person.fields.first { it.name == "sms" }.oneofName)
        assertEquals(listOf("contact"), person.oneofs)
        assertEquals(listOf("MOBILE", "HOME", "WORK"), person.enums.first().values.map { it.name })
        assertEquals("PhoneType", person.messages.first().fields.first { it.name == "type" }.type.name)
        val service = s.services.first()
        assertEquals("AddressBookService", service.name)
        assertEquals(2, service.rpcs.size)
        assertFalse(service.rpcs[0].clientStreaming)
        assertTrue(service.rpcs[1].clientStreaming)
        assertTrue(service.rpcs[1].serverStreaming)
        val empty = s.messages.first { it.name == "Empty" }
        assertTrue(empty.fields.isEmpty())
    }

    @Test
    fun parsesProto2AndRejectsProto3Required() {
        val p2 = ProtoParserFacade.parse("syntax = \"proto2\"; message M { required int32 a = 1; optional string b = 2; repeated bool c = 3; }")
        assertEquals("proto2", p2.syntax)
        assertEquals(FieldLabel.REQUIRED, p2.messages.first().fields.first().label)
        val err = ProtoParserFacade.tryParse("syntax = \"proto3\"; message M { required int32 a = 1; }")
        assertTrue(err.isFailure)
        assertTrue(err.exceptionOrNull()!!.message!!.contains("required"))
    }

    @Test
    fun reportsPreciseSyntaxErrors() {
        fun errorOf(text: String): ProtoParseException {
            try {
                ProtoParserFacade.parse(text)
                fail("Expected ProtoParseException")
            } catch (e: ProtoParseException) {
                return e
            }
            throw AssertionError("unreachable")
        }
        val missingSemicolon = errorOf("syntax = \"proto3\"; message M { string name = 1 }")
        assertTrue(missingSemicolon.message!!.contains("Line 1"))
        assertTrue(missingSemicolon.message!!.contains("';'"))
        val dup = errorOf("syntax = \"proto3\"; message M { string a = 1; int32 b = 1; }")
        assertTrue(dup.message!!.contains("reuses field number 1"))
        val reserved = errorOf("syntax = \"proto3\"; message M { string a = 19001; }")
        assertTrue(reserved.message!!.contains("reserved"))
        val noZero = errorOf("syntax = \"proto3\"; enum E { ONE = 1; }")
        assertTrue(noZero.message!!.contains("zero"))
        val unterminated = errorOf("syntax = \"proto3\"; message M { string a = 1;")
        assertTrue(unterminated.message!!.contains("Unterminated message"))
        val unknown = errorOf("syntax = \"proto3\"; nonsense foo;")
        assertTrue(unknown.message!!.contains("Unexpected token"))
        val badKey = errorOf("syntax = \"proto3\"; message M { map<float, string> m = 1; }")
        assertTrue(badKey.message!!.contains("map key"))
    }

    @Test
    fun generatesCodeForAllEightTargets() {
        val s = schema()
        assertEquals(8, ProtoTarget.entries.size)
        val files = ProtoCodeGen.generateAll(s)
        assertEquals(8, files.size)
        files.forEach { f ->
            assertTrue("Empty output for ${f.target}", f.content.length > 100)
            assertTrue(f.content.contains("RECODEX"))
            assertTrue(f.fileName.isNotBlank())
        }
        val byTarget = files.associateBy { it.target }

        val kotlin = byTarget.getValue(ProtoTarget.KOTLIN)
        assertEquals("addressbook.kt", kotlin.fileName)
        assertTrue(kotlin.content.contains("package com.example.tutorial"))
        assertTrue(kotlin.content.contains("data class Person("))
        assertTrue(kotlin.content.contains("val name: String = \"\""))
        assertTrue(kotlin.content.contains("val phones: List<Person.PhoneNumber> = emptyList()"))
        assertTrue(kotlin.content.contains("enum class PhoneType(val number: Int)"))
        assertTrue(kotlin.content.contains("val labels: Map<String, String> = emptyMap()"))
        assertTrue(kotlin.content.contains("val nickname: String? = null"))
        assertTrue(kotlin.content.contains("interface AddressBookService"))
        assertTrue(kotlin.content.contains("suspend fun getPerson("))
        assertTrue(kotlin.content.contains("class Empty"))

        val java = byTarget.getValue(ProtoTarget.JAVA)
        assertEquals("AddressBookProto.java", java.fileName)
        assertTrue(java.content.contains("public final class AddressBookProto"))
        assertTrue(java.content.contains("public static final class Person"))
        assertTrue(java.content.contains("private java.util.List<Person.PhoneNumber> phones = new java.util.ArrayList<>()"))
        assertTrue(java.content.contains("java.util.Map<String, String>"))
        assertTrue(java.content.contains("public enum PhoneType"))
        assertTrue(java.content.contains("public Person setName(String value)"))
        assertTrue(java.content.contains("public interface AddressBookService"))

        val cpp = byTarget.getValue(ProtoTarget.CPP)
        assertEquals("addressbook.pb.h", cpp.fileName)
        assertTrue(cpp.content.contains("namespace tutorial"))
        assertTrue(cpp.content.contains("struct Person"))
        assertTrue(cpp.content.contains("std::shared_ptr<Person::PhoneNumber>"))
        assertTrue(cpp.content.contains("std::map<std::string, std::string>"))
        assertTrue(cpp.content.contains("enum class PhoneType : int32_t"))
        assertTrue(cpp.content.contains("AddressBookService"))

        val python = byTarget.getValue(ProtoTarget.PYTHON)
        assertEquals("addressbook_pb2.py", python.fileName)
        assertTrue(python.content.contains("@dataclass"))
        assertTrue(python.content.contains("class Person:"))
        assertTrue(python.content.contains("class Person_PhoneNumber:"))
        assertTrue(python.content.contains("phones: List[Person_PhoneNumber] = field(default_factory=list)"))
        assertTrue(python.content.contains("labels: Dict[str, str] = field(default_factory=dict)"))
        assertTrue(python.content.contains("class Person_PhoneType(IntEnum):"))
        assertTrue(python.content.contains("class AddressBookService:"))
        assertTrue(!python.content.contains("ServiceService"))

        val go = byTarget.getValue(ProtoTarget.GO)
        assertEquals("addressbook.pb.go", go.fileName)
        assertTrue(go.content.contains("package tutorial"))
        assertTrue(go.content.contains("type Person struct"))
        assertTrue(go.content.contains("Phones []*Person_PhoneNumber"))
        assertTrue(go.content.contains("Labels map[string]string"))
        assertTrue(go.content.contains("type Person_PhoneType int32"))
        assertTrue(go.content.contains("type AddressBookServiceServer interface"))
        assertTrue(go.content.contains("import \"context\""))

        val csharp = byTarget.getValue(ProtoTarget.CSHARP)
        assertEquals("AddressBookProto.cs", csharp.fileName)
        assertTrue(csharp.content.contains("namespace com.example.tutorial"))
        assertTrue(csharp.content.contains("public sealed class Person"))
        assertTrue(csharp.content.contains("List<Person.PhoneNumber> Phones { get; set; }"))
        assertTrue(csharp.content.contains("Dictionary<string, string> Labels"))
        assertTrue(csharp.content.contains("public interface IAddressBookService"))

        val js = byTarget.getValue(ProtoTarget.JAVASCRIPT)
        assertEquals("addressbook_pb.js", js.fileName)
        assertTrue(js.content.contains("export const Status = Object.freeze"))
        assertTrue(js.content.contains("export class Person"))
        assertTrue(js.content.contains("export class Person_PhoneNumber"))
        assertTrue(js.content.contains("this.phones = [];"))
        assertTrue(js.content.contains("export class AddressBookService"))

        val ts = byTarget.getValue(ProtoTarget.TYPESCRIPT)
        assertEquals("addressbook.ts", ts.fileName)
        assertTrue(ts.content.contains("export enum Status"))
        assertTrue(ts.content.contains("export interface Person {"))
        assertTrue(ts.content.contains("phones: Person_PhoneNumber[];"))
        assertTrue(ts.content.contains("labels: Record<string, string>;"))
        assertTrue(ts.content.contains("nickname?: string;"))
        assertTrue(ts.content.contains("export interface AddressBookService"))
    }

    @Test
    fun codegenRejectsUnknownTypes() {
        val bad = ProtoParserFacade.parse("syntax = \"proto3\"; message M { MissingType x = 1; }")
        ProtoTarget.entries.forEach { target ->
            try {
                ProtoCodeGen.generate(bad, target)
                fail("Expected ProtoModelException for $target")
            } catch (e: ProtoModelException) {
                assertTrue(e.message!!.contains("MissingType"))
            }
        }
    }

    @Test
    fun buildsRealProtobufDescriptor() {
        val file = ProtoDescriptors.buildFileDescriptor(schema())
        val person = file.findMessageTypeByName("Person")
        assertNotNull(person)
        assertEquals("tutorial.Person", person!!.fullName)
        assertEquals(7, person.fields.size)
        val nickname = person.findFieldByName("nickname")
        assertTrue(nickname.hasOptionalKeyword())
        val labels = person.findFieldByName("labels")
        assertTrue(labels.isMapField)
        val phones = person.findFieldByName("phones")
        assertTrue(phones.isRepeated)
        assertEquals("tutorial.Person.PhoneNumber", phones.messageType.fullName)
        val type = person.findNestedTypeByName("PhoneNumber").findFieldByName("type")
        assertTrue(type.enumType.fullName == "tutorial.Person.PhoneType")
        val service = file.findServiceByName("AddressBookService")
        assertEquals("tutorial.Person", service.methods[0].inputType.fullName)
        assertTrue(service.methods[1].isClientStreaming)
        assertTrue(service.methods[1].isServerStreaming)
        assertEquals(listOf("tutorial.Person", "tutorial.Empty"), ProtoDescriptors.topLevelMessages(schema()))
    }

    @Test
    fun decodesBinaryProtobufDataWithSchema() {
        val s = schema()
        val hex = "0a05416c696365102a22070a0335353510012a0d0a04726f6c65120561646d696e"
        val bytes = HexInput.parse(hex)
        val decoded = ProtoDescriptors.decode(s, "tutorial.Person", bytes)
        assertTrue(decoded.contains("tutorial.Person {"))
        assertTrue(decoded.contains("name: \"Alice\""))
        assertTrue(decoded.contains("id: 42"))
        assertTrue(decoded.contains("phones {"))
        assertTrue(decoded.contains("number: \"555\""))
        assertTrue(decoded.contains("type: HOME"))
        assertTrue(decoded.contains("labels: { key: \"role\", value: \"admin\" }"))
        // Short message name also works.
        val decodedShort = ProtoDescriptors.decode(s, "Person", bytes)
        assertEquals(decoded, decodedShort)
        // Empty input and corrupt input are rejected with clear errors.
        try {
            ProtoDescriptors.decode(s, "Person", ByteArray(0))
            fail("Expected ProtoModelException")
        } catch (e: ProtoModelException) { assertTrue(e.message!!.contains("empty")) }
        try {
            ProtoDescriptors.decode(s, "Person", byteArrayOf(0x0a, 0x7f, 0x01))
            fail("Expected ProtoModelException")
        } catch (e: ProtoModelException) { assertTrue(e.message!!.contains("Invalid protobuf data")) }
    }

    @Test
    fun hexInputValidation() {
        assertTrue(HexInput.parse("08 96 01").contentEquals(byteArrayOf(0x08, 0x96.toByte(), 0x01)))
        assertTrue(HexInput.parse("0x08, 0x96, 0x01").size == 3)
        try { HexInput.parse("0g"); fail() } catch (e: ProtoModelException) { assertTrue(e.message!!.contains("Invalid hex")) }
        try { HexInput.parse("abc"); fail() } catch (e: ProtoModelException) { assertTrue(e.message!!.contains("odd")) }
        try { HexInput.parse("  "); fail() } catch (e: ProtoModelException) { assertTrue(e.message!!.contains("Enter hex")) }
    }

    @Test
    fun importsAreReportedForDecoding() {
        val s = ProtoParserFacade.parse("syntax = \"proto3\"; import \"other.proto\"; message M { string a = 1; }")
        assertEquals(listOf("other.proto"), s.imports)
        try {
            ProtoDescriptors.decode(s, "M", byteArrayOf(0x0a, 0x01, 0x41))
            fail("Expected ProtoModelException")
        } catch (e: ProtoModelException) {
            assertTrue(e.message!!.contains("self-contained"))
        }
    }
}
