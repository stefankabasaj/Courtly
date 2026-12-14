BEGIN { FS = "|" }
FILENAME == ARGV[1] { expected[$1] = $0; next }
{
    if (!($1 in expected)) print "Unexpected object: " $1
    else if (expected[$1] != $0) print "Changed object: " $1
    delete expected[$1]
}
END { for (key in expected) print "Missing object: " key }
