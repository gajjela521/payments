.PHONY: project open clean

# Generate the Xcode project from project.yml (requires: brew install xcodegen)
project:
	xcodegen generate

open: project
	open EMVReader.xcodeproj

clean:
	rm -rf EMVReader.xcodeproj build DerivedData
